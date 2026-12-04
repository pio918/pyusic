"""yt-dlp as a library (no executable needed): the extractor used on Android."""
from __future__ import annotations


def extract(url: str, flat: bool = True, playlist_end: int | None = None) -> dict | None:
    """Blocking. Same JSON shape as `yt-dlp -J` (with --flat-playlist when `flat`)."""
    import yt_dlp

    opts = {"quiet": True, "no_warnings": True, "skip_download": True, "noplaylist": not flat,
            "ignoreerrors": True}
    if flat:
        opts["extract_flat"] = "in_playlist"
    if playlist_end:
        opts["playlistend"] = playlist_end
    with yt_dlp.YoutubeDL(opts) as ydl:
        info = ydl.extract_info(url, download=False)
        return ydl.sanitize_info(info) if info else None


def version() -> str:
    import yt_dlp
    return yt_dlp.version.__version__
