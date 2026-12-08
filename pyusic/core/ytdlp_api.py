"""yt-dlp as a library (no executable needed): the extractor used on Android."""
from __future__ import annotations


import contextlib
import threading

_gate = threading.Condition()
_active = 0                 # extractions running now
_probing = False            # a candidate yt-dlp is being tried: nothing else may import yt_dlp meanwhile


@contextlib.contextmanager
def exclusive():
    """Hold off every `extract` (and wait for the running ones) while the yt_dlp modules are swapped for a probe."""
    global _probing
    with _gate:
        _gate.wait_for(lambda: _active == 0 and not _probing)
        _probing = True
    try:
        yield
    finally:
        with _gate:
            _probing = False
            _gate.notify_all()


def extract(url: str, flat: bool = True, playlist_end: int | None = None, extra: dict | None = None) -> dict | None:
    """Blocking. Same JSON shape as `yt-dlp -J` (with --flat-playlist when `flat`)."""
    global _active
    with _gate:
        _gate.wait_for(lambda: not _probing)
        _active += 1
    try:
        return extract_unguarded(url, flat, playlist_end, extra)
    finally:
        with _gate:
            _active -= 1
            _gate.notify_all()


def extract_unguarded(url: str, flat: bool = True, playlist_end: int | None = None, extra: dict | None = None) -> dict | None:
    import yt_dlp

    opts = {"quiet": True, "no_warnings": True, "skip_download": True, "noplaylist": not flat,
            "ignoreerrors": bool(flat)}      # a playlist skips its broken entries; one video must say why it failed
    if flat:
        opts["extract_flat"] = "in_playlist"
    if playlist_end:
        opts["playlistend"] = playlist_end
    opts.update(extra or {})
    with yt_dlp.YoutubeDL(opts) as ydl:
        info = ydl.extract_info(url, download=False)
        return ydl.sanitize_info(info) if info else None


def version() -> str:
    import yt_dlp
    return yt_dlp.version.__version__
