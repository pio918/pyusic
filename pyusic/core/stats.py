"""Listening statistics: an append-only event log plus incremental aggregates.

Files (in one folder): `events.jsonl` (one JSON line per slice of listening, never rewritten) and `stats.json`
(aggregates + `offset`, the byte position in the log they already include). Loading replays the log from `offset`,
so a crash between two flushes loses nothing, and the aggregates can always be rebuilt from the log.

An event is a slice of listening time on one track: `{ts, day, hour, id, title, artist, duration, ms, play_id,
counted}`. A track "counts" as a play (Last.fm style) once the slices of one `play_id` add up to 30 s or half the
track, whichever is less; the slice that crosses the line carries `counted: true`. Pauses never count as listening.

Genres: yt-dlp does not give them (checked on real tracks: `genre` empty, `categories` always "Music"), so they
come from `genres.py` (opt-in, per artist). The summary has `genres: null` when that is off, else minutes per genre
(`name: null` = unknown).

Pure core, no UI. Days and hours are local time and are stored in the event, so a later time-zone change does not
move old listening. All errors are ValueError.
"""
from __future__ import annotations

import json
import os
import functools
import re
import threading
import time
from datetime import date, timedelta
from pathlib import Path

PLAY_MIN_MS = 30_000
MAX_SLICE_MS = 6 * 3600 * 1000          # a single slice longer than this is a bug upstream: ignored
SERIES_DAYS = 14
VERSION = 3          # 3: reposts credited to the artist in the title, no "?" artist; 2: label channels, genres from titles (older aggregates are rebuilt from the log)
UNKNOWN = "?"        # kept in the data; never shown as an artist (summaries leave it out)
PERIODS = ("today", "week", "month", "year", "all")


# Channels of labels and compilation uploaders: the channel is not the artist, the title ("Artist - Song | Genre | NCS ...") is.
LABELS = {"nocopyrightsounds", "ncs", "monstercat", "monstercat uncaged", "monstercat instinct", "trap nation", "proximity",
          "chill nation", "majestic casual", "the sound you need", "selected", "mrsuicidesheep", "lyrical lemonade", "colors"}
_DASH = re.compile(r"\s+[-\u2013\u2014]\s+")
_FEAT = re.compile(r"\s+(?:feat\.?|ft\.?|featuring|with)\s+|\s+&\s+|\s+x\s+|\s+vs\.?\s+|,\s*", re.I)
_TAG_GENRE = re.compile(r"\|\s*([^|]{2,40}?)\s*\|\s*(?:NCS|Monstercat|Copyright Free)", re.I)


def title_parts(title: str) -> tuple[str, str | None]:
    """('first artist', genre or None) from a title like 'A & B - Song (feat. C) | Progressive House | NCS ...'; ('', None) if none."""
    t = title or ""
    m = _TAG_GENRE.search(t)
    head = t.split(" | ")[0]
    parts = _DASH.split(head, maxsplit=1)
    artist = _FEAT.split(parts[0].strip())[0].strip() if len(parts) == 2 else ""
    return artist, (m.group(1).strip() if m else None)


def _flat(s: str) -> str:
    return "".join(re.findall(r"\w+", s.casefold()))


def artist_of(channel: str, topic: bool = False, title: str = "") -> str:
    """Artist name from a YouTube channel name: ' - Topic', 'VEVO' and 'OFFICIAL' lose their suffix; a label channel
    (NoCopyrightSounds...) or a re-uploader (a channel that is not named in a title like 'Artist - Song (Lyrics)')
    gives way to the artist named in [title]. '?' when there is nothing to go on."""
    a = (channel or "").strip()
    official = topic or a.endswith((" - Topic", "VEVO", "Vevo", " OFFICIAL", " Official"))
    for suf in (" - Topic", "VEVO", "Vevo", " OFFICIAL", " Official"):
        if a.endswith(suf) and len(a) > len(suf):
            a = a[: -len(suf)].strip()
    named = title_parts(title)[0]
    if a.casefold() in LABELS or a in ("", UNKNOWN):
        if named:
            a = named
    elif named and not official and _flat(a) not in _flat(title) and _flat(named) != _flat(a) and len(named.split()) <= 4:
        a = named                              # a repost: the channel is not the artist, the title says who is
    return a or UNKNOWN


def _empty() -> dict:
    return {"version": VERSION, "offset": 0, "total_ms": 0, "total_plays": 0, "first_ts": 0.0,
            "hours": [0] * 24, "days": {}, "tracks": {}, "tag_genres": {}}


def _ekey(e: dict) -> tuple:
    return (round(float(e["ts"]), 3), e["id"], e["play_id"])


def _valid_event(e) -> bool:
    return (isinstance(e, dict) and isinstance(e.get("ts"), (int, float)) and not isinstance(e.get("ts"), bool)
            and isinstance(e.get("day"), str) and len(e["day"]) == 10
            and isinstance(e.get("hour"), int) and not isinstance(e.get("hour"), bool)
            and isinstance(e.get("id"), str) and e["id"] and isinstance(e.get("title"), str)
            and isinstance(e.get("artist"), str) and isinstance(e.get("play_id"), str)
            and isinstance(e.get("ms"), int) and not isinstance(e.get("ms"), bool) and 0 < e["ms"] <= MAX_SLICE_MS)


def _locked(fn):
    @functools.wraps(fn)
    def wrapper(self, *a, **kw):
        with self._lock:
            return fn(self, *a, **kw)
    return wrapper


class Stats:
    def __init__(self, folder: str | Path, clock=time.time) -> None:
        self.dir = Path(folder)
        self.dir.mkdir(parents=True, exist_ok=True)
        self.events = self.dir / "events.jsonl"
        self.file = self.dir / "stats.json"
        self.clock = clock
        self._lock = threading.RLock()        # the service thread records while the main thread flushes
        self._cum: dict[str, int] = {}        # play_id -> ms so far (only recent ones)
        self._dirty = 0
        self.agg = _empty()
        self._load()

    # ---- load / save ----
    def _load(self) -> None:
        try:
            a = json.loads(self.file.read_text())
            if isinstance(a, dict) and a.get("version") == VERSION and isinstance(a.get("days"), dict):
                self.agg = {**_empty(), **a}
        except (OSError, ValueError):
            pass
        try:
            raw = self.events.read_bytes()
        except OSError:
            raw = b""
        off = int(self.agg.get("offset", 0) or 0)
        if off > len(raw):                                   # log was replaced or truncated: start over
            self.agg, off = _empty(), 0
        end = raw.rfind(b"\n") + 1                           # a torn last line is dropped
        if end < len(raw):
            with open(self.events, "r+b") as f:
                f.truncate(end)
        for line in raw[off:end].splitlines():
            try:
                self._apply(json.loads(line))
            except (ValueError, KeyError, TypeError):
                continue
        self.agg["offset"] = end

    @_locked
    def flush(self) -> None:
        if not self._dirty:
            return
        self.agg["offset"] = self.events.stat().st_size if self.events.exists() else 0
        tmp = self.file.with_suffix(".tmp")
        tmp.write_text(json.dumps(self.agg, separators=(",", ":")))
        os.replace(tmp, self.file)
        self._dirty = 0

    # ---- recording ----
    @_locked
    def record(self, track: dict, ms: int, play_id: str, source: str = "") -> bool:
        """Add [ms] of listening to [track] ({id, title, channel, duration, topic}). Returns whether it was stored."""
        if not isinstance(track, dict) or not isinstance(track.get("id"), str) or not track["id"]:
            raise ValueError("invalid track")
        if not isinstance(ms, int) or isinstance(ms, bool) or ms <= 0 or ms > MAX_SLICE_MS or not play_id:
            return False
        now = self.clock()
        lt = time.localtime(now)
        dur = max(int(track.get("duration") or 0), 0)
        need = min(PLAY_MIN_MS, dur * 500) if dur else PLAY_MIN_MS      # half the track (ms) or 30 s
        before = self._cum.get(play_id, 0)
        after = before + ms
        self._cum[play_id] = after
        if len(self._cum) > 64:
            del self._cum[next(iter(self._cum))]
        ev = {"ts": round(now, 3), "day": time.strftime("%Y-%m-%d", lt), "hour": lt.tm_hour, "id": track["id"],
              "title": str(track.get("title", ""))[:200],
              "artist": artist_of(str(track.get("channel", "")), bool(track.get("topic")), str(track.get("title", ""))),
              "duration": dur, "ms": ms, "play_id": str(play_id), "counted": before < need <= after}
        if source:
            ev["source"] = str(source)[:20]
        with open(self.events, "a", encoding="utf-8") as f:
            f.write(json.dumps(ev, ensure_ascii=False, separators=(",", ":")) + "\n")
        self._apply(ev)
        self._dirty += 1
        if self._dirty >= 20 or ev["counted"]:
            self.flush()
        return True

    def _apply(self, ev: dict) -> None:
        a, ms, day = self.agg, int(ev["ms"]), str(ev["day"])
        ev = {**ev, "artist": artist_of(ev["artist"], title=ev["title"])}      # older events kept the label's name
        tag = title_parts(ev["title"])[1]
        if tag:
            a["tag_genres"][ev["artist"]] = tag
        plays = 1 if ev.get("counted") else 0
        a["total_ms"] += ms
        a["total_plays"] += plays
        if not a["first_ts"] or ev["ts"] < a["first_ts"]:
            a["first_ts"] = ev["ts"]
        a["hours"][int(ev["hour"]) % 24] += ms
        d = a["days"].setdefault(day, {"ms": 0, "plays": 0, "artists": {}, "tracks": {}})
        d["ms"] += ms
        d["plays"] += plays
        for bucket, key in ((d["artists"], ev["artist"]), (d["tracks"], ev["id"])):
            cell = bucket.setdefault(key, [0, 0])
            cell[0] += ms
            cell[1] += plays
        a["tracks"][ev["id"]] = [ev["title"], ev["artist"]]

    # ---- backup support ----
    @_locked
    def export_events(self) -> list[dict]:
        """Every logged event, oldest first (what a backup stores)."""
        self.flush()
        out = []
        try:
            raw = self.events.read_bytes()
        except OSError:
            return out
        for line in raw[: raw.rfind(b"\n") + 1].splitlines():
            try:
                ev = json.loads(line)
            except ValueError:
                continue
            if _valid_event(ev):
                out.append(ev)
        return out

    @_locked
    def import_events(self, events: list, mode: str = "merge") -> int:
        """Merge (add unseen events, keyed by ts+id+play_id) or replace the log with [events]; returns how many were added.
        Invalid events are skipped. A replace keeps a copy of the old log (`events.before-import-*.jsonl`, newest 3)."""
        if mode not in ("merge", "replace"):
            raise ValueError("invalid mode")
        good = [e for e in events if _valid_event(e)]
        if mode == "replace":
            if self.events.exists():
                self.events.replace(self.dir / f"events.before-import-{int(self.clock())}.jsonl")
                for old in sorted(self.dir.glob("events.before-import-*.jsonl"))[:-3]:
                    old.unlink(missing_ok=True)
            self.file.unlink(missing_ok=True)
            self.agg, self._cum, self._dirty = _empty(), {}, 0
            seen: set = set()
        else:
            seen = {_ekey(e) for e in self.export_events()}
        fresh = []
        for e in sorted(good, key=lambda e: e["ts"]):
            k = _ekey(e)
            if k not in seen:
                seen.add(k)
                fresh.append(e)
        with open(self.events, "a", encoding="utf-8") as f:
            for e in fresh:
                f.write(json.dumps(e, ensure_ascii=False, separators=(",", ":")) + "\n")
                self._apply(e)
        self._dirty += 1
        self.flush()
        return len(fresh)

    @_locked
    def remove(self, kind: str, key: str) -> int:
        """Forget listening done by mistake: every event of one track (kind "track", key = video id) or of one artist
        (kind "artist", key = the name shown in the statistics). Rewrites the log without them, rebuilds the totals and
        keeps a copy of the old log (`events.before-remove-*.jsonl`, newest 3). Returns how many events were removed."""
        if kind not in ("track", "artist") or not isinstance(key, str) or not key:
            raise ValueError("invalid removal")
        self.flush()
        keep, gone = [], 0
        for ev in self.export_events():
            who = ev["id"] if kind == "track" else artist_of(ev["artist"], title=ev["title"])
            if who == key:
                gone += 1
            else:
                keep.append(ev)
        if not gone:
            return 0
        if self.events.exists():
            self.events.replace(self.dir / f"events.before-remove-{int(self.clock())}.jsonl")
            for old in sorted(self.dir.glob("events.before-remove-*.jsonl"))[:-3]:
                old.unlink(missing_ok=True)
        self.file.unlink(missing_ok=True)
        self.agg, self._cum, self._dirty = _empty(), {}, 0
        with open(self.events, "a", encoding="utf-8") as f:
            for ev in keep:
                f.write(json.dumps(ev, ensure_ascii=False, separators=(",", ":")) + "\n")
                self._apply(ev)
        self._dirty += 1
        self.flush()
        return gone

    @_locked
    def clear(self) -> None:
        self.events.unlink(missing_ok=True)
        self.file.unlink(missing_ok=True)
        self.agg, self._cum, self._dirty = _empty(), {}, 0

    # ---- queries ----
    def _days_in(self, period: str, today: date) -> list[str]:
        if period == "today":
            lo = today
        elif period == "week":
            lo = today - timedelta(days=today.weekday())
        elif period == "month":
            lo = today.replace(day=1)
        elif period == "year":
            lo = today.replace(month=1, day=1)
        elif period == "all":
            return sorted(self.agg["days"])
        else:
            raise ValueError(f"invalid period: {period!r}")
        return [k for k in sorted(self.agg["days"]) if k >= lo.isoformat()]

    def tag_genre(self, artist: str) -> str | None:
        """The genre a title named for [artist] (e.g. NCS uploads say it in the title), or None."""
        return self.agg["tag_genres"].get(artist)

    def artists(self) -> list[str]:
        """Every artist heard so far, most listened first (what genre lookups should cover)."""
        tot: dict[str, int] = {}
        for d in self.agg["days"].values():
            for a, (ms, _pl) in d["artists"].items():
                tot[a] = tot.get(a, 0) + ms
        return [a for a, _ in sorted(tot.items(), key=lambda kv: -kv[1])]

    def summary(self, period: str = "week", n: int = 10, genre_of=None) -> dict:
        today = date.fromtimestamp(self.clock())
        keys = self._days_in(period, today)
        days = [self.agg["days"][k] for k in keys]
        artists: dict[str, list[int]] = {}
        tracks: dict[str, list[int]] = {}
        for d in days:
            for src, dst in ((d["artists"], artists), (d["tracks"], tracks)):
                for k, (ms, pl) in src.items():
                    cell = dst.setdefault(k, [0, 0])
                    cell[0] += ms
                    cell[1] += pl
        top_artists = sorted(((k, v) for k, v in artists.items() if k != UNKNOWN), key=lambda kv: (-kv[1][0], kv[0]))[:n]
        top_tracks = sorted(tracks.items(), key=lambda kv: (-kv[1][1], -kv[1][0], kv[0]))[:n]
        series = []
        for i in range(SERIES_DAYS - 1, -1, -1):
            k = (today - timedelta(days=i)).isoformat()
            series.append({"day": k, "ms": self.agg["days"].get(k, {}).get("ms", 0)})
        a = self.agg
        hours = a["hours"]
        return {
            "period": period,
            "ms": sum(d["ms"] for d in days),
            "plays": sum(d["plays"] for d in days),
            "days_active": len([d for d in days if d["ms"] > 0]),
            "top_artists": [{"name": k, "ms": v[0], "plays": v[1], **({"genre": genre_of(k)} if genre_of else {})}
                            for k, v in top_artists],
            "top_tracks": [{"id": k, "title": a["tracks"].get(k, ["", ""])[0], "artist": a["tracks"].get(k, ["", ""])[1].replace(UNKNOWN, ""),
                            "ms": v[0], "plays": v[1]} for k, v in top_tracks],
            "series": series,
            "total_ms": a["total_ms"], "total_plays": a["total_plays"], "first_ts": a["first_ts"],
            "streak": self._streak(today),
            "best_hour": hours.index(max(hours)) if max(hours) > 0 else None,
            "genres": self._genres(artists, genre_of, n),
            "artist_month": self._artist_month(today),
        }

    def _artist_month(self, today: date):
        """The most listened artist of the current calendar month, or None."""
        tot: dict[str, int] = {}
        for k in self._days_in("month", today):
            for a, (ms, _pl) in self.agg["days"][k]["artists"].items():
                if a != UNKNOWN:
                    tot[a] = tot.get(a, 0) + ms
        if not tot:
            return None
        name = min(tot, key=lambda a: (-tot[a], a))
        return {"name": name, "ms": tot[name]}

    @staticmethod
    def _genres(artists: dict, genre_of, n: int):
        """Minutes per genre (the genre of an artist applies to all their tracks); None when genres are switched off."""
        if genre_of is None:
            return None
        out: dict[str | None, list[int]] = {}
        for a, (ms, pl) in artists.items():
            if a == UNKNOWN:
                continue
            cell = out.setdefault(genre_of(a), [0, 0])
            cell[0] += ms
            cell[1] += pl
        rows = sorted(out.items(), key=lambda kv: (kv[0] is None, -kv[1][0], kv[0] or ""))     # unknown last
        return [{"name": g, "ms": v[0], "plays": v[1]} for g, v in rows[:n]]

    def _streak(self, today: date) -> int:
        """Consecutive days with listening, ending today (or yesterday: the day is not over yet)."""
        have = {k for k, d in self.agg["days"].items() if d["ms"] > 0}
        day = today if today.isoformat() in have else today - timedelta(days=1)
        n = 0
        while day.isoformat() in have:
            n += 1
            day -= timedelta(days=1)
        return n
