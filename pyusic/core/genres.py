"""Genres per artist from public web services (opt-in), cached on disk.

yt-dlp gives no genre (checked on real tracks), so the genre of an artist is looked up online:
1. iTunes Search (`entity=musicArtist`): the first result whose name equals the artist (case-insensitive) and has a genre.
2. MusicBrainz artist search: the best tag of an artist with score >= 90 and the same name.
Only artist NAMES are sent, nothing else. Results (including "no genre found") are cached in `genres.json`
(`{artist_key: {"genre": str|None, "source": str, "ts": float}}`); "not found" is retried after 30 days. A network
error is never cached: the artist is simply tried again next time.

The caller turns this on (setting `genres_online`, off by default). `fetch(url) -> dict` is injectable for tests.
Pure core: stdlib only.
"""
from __future__ import annotations

import json
import os
import time
import urllib.parse
import urllib.request
from pathlib import Path

UA = "Pyusic/0.1 (personal project)"       # generic on purpose: no personal details in requests
RETRY_NOT_FOUND_S = 30 * 86400
MB_MIN_INTERVAL = 1.1                       # MusicBrainz asks for at most one request per second


class Transient(Exception):
    """Network trouble or a busy service: do not cache, stop this run."""


def key(artist: str) -> str:
    return " ".join(artist.casefold().split())


def _fetch(url: str) -> dict:
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": UA}), timeout=10) as f:
            return json.load(f)
    except Exception as e:                  # URLError, HTTPError (503), timeouts, bad JSON
        raise Transient(str(e)) from None


def _pretty(tag: str) -> str:
    return " ".join(w.capitalize() for w in tag.split())


def lookup(artist: str, fetch=None, sleep=time.sleep) -> tuple[str | None, str]:
    """(genre or None, source). Raises Transient on network trouble."""
    fetch = fetch or _fetch                 # looked up at call time so tests can replace it
    name = key(artist)
    d = fetch("https://itunes.apple.com/search?" + urllib.parse.urlencode({"term": artist, "entity": "musicArtist", "limit": 5}))
    for r in d.get("results", []):
        if key(str(r.get("artistName", ""))) == name and r.get("primaryGenreName"):
            return str(r["primaryGenreName"]), "itunes"
    sleep(MB_MIN_INTERVAL)
    d = fetch("https://musicbrainz.org/ws/2/artist?" + urllib.parse.urlencode({"query": f'artist:"{artist}"', "fmt": "json", "limit": 3}))
    for a in d.get("artists", []):
        if key(str(a.get("name", ""))) == name and int(a.get("score", 0)) >= 90:
            tags = sorted(a.get("tags", []), key=lambda t: -int(t.get("count", 0)))
            if tags:
                return _pretty(str(tags[0]["name"])), "musicbrainz"
            break
    return None, "none"


class GenreCache:
    def __init__(self, folder: str | Path, clock=time.time) -> None:
        self.file = Path(folder) / "genres.json"
        self.clock = clock
        try:
            data = json.loads(self.file.read_text())
            self.data: dict = data if isinstance(data, dict) else {}
        except (OSError, ValueError):
            self.data = {}

    def get(self, artist: str) -> str | None:
        e = self.data.get(key(artist))
        return e.get("genre") if isinstance(e, dict) else None

    def manual(self, artist: str) -> str | None:
        e = self.data.get(key(artist))
        return e.get("genre") if isinstance(e, dict) and e.get("source") == "manual" else None

    def set_manual(self, artist: str, genre: str) -> str | None:
        """The user's own genre for [artist] (kept until changed; survives `clear(keep_manual=True)`).
        An empty [genre] removes the correction, so the artist is looked up again. Returns the stored genre."""
        k = key(artist)
        g = " ".join(str(genre or "").split())[:40]
        if not k or k == key("?"):
            raise ValueError("invalid artist")
        if g:
            self.data[k] = {"genre": g, "source": "manual", "ts": self.clock()}
        else:
            self.data.pop(k, None)
        self.save()
        return g or None

    def known(self, artist: str) -> bool:
        e = self.data.get(key(artist))
        if not isinstance(e, dict):
            return False
        if e.get("source") == "manual":
            return True
        return bool(e.get("genre")) or self.clock() - float(e.get("ts", 0)) < RETRY_NOT_FOUND_S

    def pending(self, artists) -> list[str]:
        return [a for a in artists if a and a != "?" and not self.known(a)]

    def resolve(self, artists, limit: int = 8, fetch=None, sleep=time.sleep) -> dict:
        """Looks up up to [limit] unknown artists. Returns {resolved, not_found, pending, stopped}."""
        todo = self.pending(artists)
        resolved = not_found = 0
        stopped = False
        for a in todo[:limit]:
            try:
                genre, source = lookup(a, fetch, sleep)
            except Transient:
                stopped = True
                break
            self.data[key(a)] = {"genre": genre, "source": source, "ts": self.clock()}
            resolved += genre is not None
            not_found += genre is None
        if resolved or not_found:
            self.save()
        return {"resolved": resolved, "not_found": not_found, "pending": len(self.pending(artists)), "stopped": stopped}

    def save(self) -> None:
        tmp = self.file.with_suffix(".tmp")
        tmp.write_text(json.dumps(self.data, ensure_ascii=False, separators=(",", ":")))
        os.replace(tmp, self.file)

    def clear(self, keep_manual: bool = False) -> None:
        self.data = {k: v for k, v in self.data.items() if keep_manual and isinstance(v, dict) and v.get("source") == "manual"}
        if self.data:
            self.save()
        else:
            self.file.unlink(missing_ok=True)
