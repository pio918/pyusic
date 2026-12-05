"""Offline downloads (Android: no ffmpeg, no yt-dlp executable; yt_dlp runs as a library).

Layout of the download folder: `<id>.m4a` (or .opus/.webm/...) plus `index.json` with metadata. A finished file is
the only proof that a track is downloaded: `.part` files are partial and are removed at startup. A downloaded track
is never "dead" (see reasons.is_permanent): a download error only describes that attempt.
"""
from __future__ import annotations

import errno
import json
import os
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Callable

from . import reasons

AUDIO_EXT = (".m4a", ".opus", ".webm", ".mp3", ".ogg", ".aac", ".flac", ".mka", ".wav")
INDEX_FILE = "index.json"
DISK_FULL = "disk full"

ABSENT, QUEUED, DOWNLOADING, DONE, ERROR = "absent", "queued", "downloading", "done", "error"


class Cancelled(Exception):
    """Raised by a downloader that noticed `cancelled()` is true."""


def yt_dlp_downloader(video_id: str, folder: Path, cancelled: Callable[[], bool] | None = None) -> Path:
    """Blocking: download one id into `folder` as `<id>.<ext>`. yt-dlp writes `<id>.<ext>.part` and renames it itself."""
    import yt_dlp

    def hook(_d: dict) -> None:
        if cancelled and cancelled():
            raise Cancelled()

    opts = {"quiet": True, "no_warnings": True, "noplaylist": True, "format": "bestaudio[ext=m4a]/bestaudio",
            "outtmpl": str(folder) + "/%(id)s.%(ext)s", "progress_hooks": [hook]}
    with yt_dlp.YoutubeDL(opts) as y:
        info = y.extract_info("https://www.youtube.com/watch?v=" + video_id, download=True)
    return Path(info["requested_downloads"][0]["filepath"])


def _reason(e: BaseException) -> str:
    """Short coded reason for a failed download (reuses `reasons`; disk full gets its own)."""
    if (isinstance(e, OSError) and e.errno == errno.ENOSPC) or "no space left" in str(e).lower():
        return DISK_FULL
    return reasons.describe_error([str(e)], type(e).__name__) or type(e).__name__


class Downloads:
    def __init__(self, folder: Path | str, downloader: Callable = yt_dlp_downloader) -> None:
        self.folder = Path(folder)
        self.downloader = downloader
        self._lock = threading.RLock()
        self._cancel = threading.Event()
        self._state: dict[str, str] = {}
        self._errors: dict[str, str] = {}
        self.folder.mkdir(parents=True, exist_ok=True)
        self._meta: dict[str, dict] = self._load_meta()
        self.cleanup()

    # ---- disk
    def _load_meta(self) -> dict[str, dict]:
        try:
            data = json.loads((self.folder / INDEX_FILE).read_text("utf-8"))
            return {k: v for k, v in data.items() if isinstance(v, dict)} if isinstance(data, dict) else {}
        except (OSError, ValueError):
            return {}

    def _save_meta(self) -> None:
        tmp = self.folder / (INDEX_FILE + ".tmp")
        tmp.write_text(json.dumps(self._meta, ensure_ascii=False, indent=1), "utf-8")
        os.replace(tmp, self.folder / INDEX_FILE)

    def _try_save(self) -> None:
        try:
            self._save_meta()
        except OSError:
            pass  # files are the truth: the index is rebuilt from the folder

    def cleanup(self) -> int:
        """Remove orphan partial files (a restart never re-downloads finished files, nor resumes half ones)."""
        n = 0
        for f in self.folder.glob("*"):
            if f.name.endswith((".part", ".tmp")) or ".part-" in f.name:
                try:
                    f.unlink()
                    n += 1
                except OSError:
                    pass
        return n

    def index(self) -> dict[str, Path]:
        """id -> local file, rebuilt from the folder (index.json only adds metadata)."""
        return {f.stem: f for f in self.folder.glob("*") if f.suffix.lower() in AUDIO_EXT and f.is_file()}

    def meta(self, video_id: str) -> dict | None:
        p = self.index().get(video_id)
        if p is None:
            return None
        with self._lock:
            m = dict(self._meta.get(video_id) or {})
        m.setdefault("id", video_id)
        m.setdefault("size", p.stat().st_size)
        return m

    def path_for(self, video_id: str) -> Path | None:
        """Local file for the player to use instead of the stream, or None."""
        return self.index().get(video_id)

    def used_bytes(self) -> int:
        total = 0
        for p in self.index().values():
            try:
                total += p.stat().st_size
            except OSError:
                pass
        return total

    # ---- state
    def state(self, video_id: str) -> str:
        if video_id in self.index():
            return DONE
        with self._lock:
            return self._state.get(video_id, ABSENT)

    def error(self, video_id: str) -> str | None:
        with self._lock:
            return self._errors.get(video_id) if self._state.get(video_id) == ERROR else None

    # ---- actions
    def cancel(self) -> None:
        """Cooperative: running downloaders see it through `cancelled()`, queued ones are skipped."""
        self._cancel.set()

    def download(self, tracks, progress: Callable[[int, int, int], None] | None = None, jobs: int = 3) -> tuple[int, int]:
        """Blocking. Downloads what is missing, `jobs` at a time. progress(done, failed, total) after each track.
        Returns (done, failed); cancelled tracks count as neither. A failing track never stops the others."""
        self._cancel.clear()
        have = self.index()
        todo, seen = [], set()
        for t in tracks:
            if getattr(t, "is_local_file", False) or t.id in have or t.id in seen:
                continue
            seen.add(t.id)
            todo.append(t)
        with self._lock:
            for t in todo:
                self._state[t.id] = QUEUED
                self._errors.pop(t.id, None)
        count = {"done": 0, "failed": 0}

        def one(t) -> None:
            if self._cancel.is_set():
                with self._lock:
                    self._state.pop(t.id, None)
                return
            with self._lock:
                self._state[t.id] = DOWNLOADING
            try:
                path = self._fetch(t.id)
            except Cancelled:
                self._drop_partial(t.id)
                with self._lock:
                    self._state.pop(t.id, None)
                return
            except Exception as e:  # any failure is that track's error only
                self._drop_partial(t.id)
                with self._lock:
                    self._state[t.id] = ERROR
                    self._errors[t.id] = _reason(e)
                    count["failed"] += 1
            else:
                with self._lock:
                    self._state.pop(t.id, None)
                    self._meta[t.id] = {"id": t.id, "title": getattr(t, "title", ""),
                                        "channel": getattr(t, "channel", ""), "duration": getattr(t, "duration", 0),
                                        "size": path.stat().st_size, "added": int(time.time())}
                    self._try_save()
                    count["done"] += 1
            if progress:
                with self._lock:
                    d, f = count["done"], count["failed"]
                progress(d, f, len(todo))

        try:
            with ThreadPoolExecutor(max_workers=max(1, jobs)) as pool:
                list(pool.map(one, todo))
        finally:
            with self._lock:  # nothing stays queued/downloading after an interruption
                for t in todo:
                    if self._state.get(t.id) in (QUEUED, DOWNLOADING):
                        self._state.pop(t.id, None)
        return count["done"], count["failed"]

    def _fetch(self, video_id: str) -> Path:
        path = Path(self.downloader(video_id, self.folder, self._cancel.is_set))
        if path.name.endswith(".part"):  # promoted only now that the download succeeded
            final = path.with_name(path.name[:-5])
            os.replace(path, final)
            path = final
        if not path.is_file() or path.stat().st_size == 0:
            path.unlink(missing_ok=True)  # an empty file must not count as downloaded
            raise OSError(f"download of {video_id} produced no file")
        if path.parent != self.folder or path.stem != video_id:
            final = self.folder / (video_id + path.suffix)
            os.replace(path, final)
            path = final
        return path

    def _drop_partial(self, video_id: str) -> None:
        for f in self.folder.glob(video_id + ".*"):
            if ".part" in f.name:
                try:
                    f.unlink()
                except OSError:
                    pass

    def remove(self, video_id: str) -> bool:
        p = self.index().get(video_id)
        with self._lock:
            self._state.pop(video_id, None)
            self._errors.pop(video_id, None)
            if self._meta.pop(video_id, None) is not None:
                self._try_save()
        if p is None:
            return False
        try:
            p.unlink()
        except OSError:
            return False
        return True

    def remove_all(self) -> int:
        n = sum(1 for i in list(self.index()) if self.remove(i))
        with self._lock:
            self._meta.clear()
            self._try_save()
        self.cleanup()
        return n
