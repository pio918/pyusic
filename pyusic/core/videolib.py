"""What the video section remembers, in its own `video.json` (never in the music library): watched videos with the
position to resume from, recent searches, the chosen quality and the channels to play as audio only."""
from __future__ import annotations

import json
import threading
import time
import uuid
from pathlib import Path

SCHEMA_VERSION = 1
MAX_VIDEOS = 200
MAX_SEARCHES = 20
RESUME_AFTER = 15          # seconds: below this a video simply starts over
PAGE_SIZES = (10, 20, 30, 50)
DEFAULT_PAGE_SIZE = 20
FEED_TTL = 30 * 60         # seconds before the favorite channels are asked again
END_SLACK = 30             # seconds from the end (or the last 5%) that count as finished


class VideoLibrary:
    def __init__(self, folder: str | Path, clock=time.time) -> None:
        self.file = Path(folder) / "video.json"
        self._clock = clock
        self._lock = threading.RLock()
        self.data = self._load()

    def _load(self) -> dict:
        try:
            data = json.loads(self.file.read_text())
            if not isinstance(data, dict):
                raise ValueError("not an object")
        except FileNotFoundError:
            data = {}
        except (OSError, ValueError):
            try:                                     # keep the broken file for a look, start empty
                self.file.replace(self.file.with_name(f"video.corrupt-{int(self._clock())}.json"))
            except OSError:
                pass
            data = {}
        data.setdefault("schema_version", SCHEMA_VERSION)     # unknown keys are kept as they are
        if not isinstance(data.get("feed"), dict):
            data["feed"] = {}
        for key in ("videos", "searches", "audio_channels", "channels"):
            if not isinstance(data.get(key), list):
                data[key] = []
        for key in ("videos", "channels"):
            data[key] = [v for v in data[key] if isinstance(v, dict) and v.get("id")]
        return data

    def _save(self) -> None:
        self.file.parent.mkdir(parents=True, exist_ok=True)
        tmp = self.file.with_suffix(f".{uuid.uuid4().hex[:8]}.tmp")
        tmp.write_text(json.dumps(self.data, indent=2))
        tmp.replace(self.file)

    def clear(self) -> None:
        """Forget everything (part of "delete all data")."""
        with self._lock:
            self.file.unlink(missing_ok=True)
            for f in self.file.parent.glob("video.corrupt-*.json"):
                f.unlink(missing_ok=True)
            self.data = self._load()

    # ---- watched videos ----

    def entry(self, video_id: str) -> dict | None:
        with self._lock:
            return next((dict(v) for v in self.data["videos"] if v["id"] == video_id), None)

    def progress(self, video: dict, position: float) -> None:
        """Remember `video` ({id, title, channel, duration}) as the latest watched, at `position` seconds."""
        vid = str(video.get("id") or "")
        if not vid:
            return
        with self._lock:
            old = self.entry(vid) or {}
            duration = int(video.get("duration") or old.get("duration") or 0)
            position = max(0, int(position))
            finished = duration > 0 and (duration - position <= min(END_SLACK, duration * 0.05) or position >= duration)
            entry = {**old, "id": vid,
                     "title": str(video.get("title") or old.get("title") or vid),
                     "channel": str(video.get("channel") or old.get("channel") or ""),
                     "channel_id": str(video.get("channel_id") or old.get("channel_id") or ""),
                     "duration": duration,
                     "position": 0 if finished or position < RESUME_AFTER else position,
                     "finished": finished,
                     "watched_at": self._clock()}
            self.data["videos"] = [entry] + [v for v in self.data["videos"] if v["id"] != vid]
            del self.data["videos"][MAX_VIDEOS:]
            self._save()

    def recent(self, n: int = 50) -> list[dict]:
        with self._lock:
            return [dict(v) for v in self.data["videos"][:n]]

    def remove(self, video_id: str) -> None:
        with self._lock:
            self.data["videos"] = [v for v in self.data["videos"] if v["id"] != video_id]
            self._save()

    # ---- searches ----

    def searches(self) -> list[str]:
        with self._lock:
            return list(self.data["searches"])

    def add_search(self, query: str) -> None:
        query = query.strip()
        if not query:
            return
        with self._lock:
            kept = [q for q in self.data["searches"] if q.casefold() != query.casefold()]
            self.data["searches"] = [query] + kept[:MAX_SEARCHES - 1]
            self._save()

    def remove_search(self, query: str = "") -> None:
        """Forget one search, or all of them when `query` is empty."""
        with self._lock:
            self.data["searches"] = [q for q in self.data["searches"] if query and q != query]
            self._save()

    # ---- favorite channels and what they published ----

    def channels(self) -> list[dict]:
        """Favorites, in the order they were added."""
        with self._lock:
            return [dict(c) for c in self.data["channels"]]

    def is_favorite(self, channel_id: str) -> bool:
        return any(c["id"] == channel_id for c in self.data["channels"])

    def set_favorite(self, channel: dict, on: bool) -> None:
        cid = str(channel.get("id") or "")
        if not cid:
            return
        with self._lock:
            old = next((c for c in self.data["channels"] if c["id"] == cid), None)
            others = [c for c in self.data["channels"] if c["id"] != cid]
            if on:
                entry = {**(old or {"added_at": self._clock()}), "id": cid}
                for key in ("name", "avatar", "followers"):
                    entry[key] = channel.get(key) or entry.get(key) or ("" if key != "followers" else 0)
                self.data["channels"] = others + [entry] if old is None else [entry if c["id"] == cid else c for c in self.data["channels"]]
            else:
                self.data["channels"] = others
                feed = self.data["feed"]
                feed["videos"] = [v for v in feed.get("videos", []) if v.get("channel_id") != cid]
            if old is None and on:
                self.data["feed"].pop("at", None)          # a new favorite: the feed is out of date
            self._save()

    def feed(self) -> dict:
        """{videos (newest first), at, stale}."""
        with self._lock:
            at = self.data["feed"].get("at", 0)
            return {"videos": [dict(v) for v in self.data["feed"].get("videos", [])], "at": at,
                    "stale": bool(self.data["channels"]) and (not at or self._clock() - at >= FEED_TTL)}

    def set_feed(self, by_channel: dict[str, list[dict]]) -> None:
        """New videos per channel. A favorite missing from `by_channel` (it could not be read) keeps its old ones."""
        with self._lock:
            favorites = {c["id"] for c in self.data["channels"]}
            videos = [v for v in self.data["feed"].get("videos", []) if v.get("channel_id") not in by_channel]
            for found in by_channel.values():
                videos += found
            videos = [v for v in videos if v.get("channel_id") in favorites]
            videos.sort(key=lambda v: v.get("published", 0), reverse=True)
            self.data["feed"] = {"videos": videos, "at": self._clock()}
            self._save()

    # ---- preferences ----

    @property
    def page_size(self) -> int:
        n = self.data.get("page_size", DEFAULT_PAGE_SIZE)
        return n if n in PAGE_SIZES else DEFAULT_PAGE_SIZE

    def set_page_size(self, size: int) -> None:
        if size in PAGE_SIZES:
            with self._lock:
                self.data["page_size"] = size
                self._save()

    @property
    def quality(self) -> int:
        """Chosen quality in lines, 0 = auto."""
        q = self.data.get("quality", 0)
        return q if isinstance(q, int) and q >= 0 else 0

    def set_quality(self, quality: int) -> None:
        with self._lock:
            self.data["quality"] = max(0, int(quality))
            self._save()

    def audio_only(self, channel: str) -> bool:
        return channel.casefold() in self.data["audio_channels"]

    def set_audio_only(self, channel: str, on: bool) -> None:
        key = channel.casefold()
        if not key:
            return
        with self._lock:
            kept = [c for c in self.data["audio_channels"] if c != key]
            self.data["audio_channels"] = kept + [key] if on else kept
            self._save()
