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
        for key in ("videos", "searches", "audio_channels"):
            if not isinstance(data.get(key), list):
                data[key] = []
        data["videos"] = [v for v in data["videos"] if isinstance(v, dict) and v.get("id")]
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

    # ---- preferences ----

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
