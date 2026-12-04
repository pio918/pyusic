"""Synchronous JSON facade over the core, for a non-Python front-end (the Android app, through Chaquopy).

Every function takes and returns plain str/int/bool or JSON text, so the bridge stays trivial. Playback itself is
not here: Kotlin plays with ExoPlayer and asks `resolve()` for a stream when a track is about to start.
Call `init()` once first."""
from __future__ import annotations

import asyncio
import json
import time
from dataclasses import asdict
from pathlib import Path

from . import youtube as yt
from . import ytdlp_api
from .reasons import describe_error, is_permanent
from .youtube import ResolveCache, Store, Track, YtError

_store: Store | None = None
_cache = ResolveCache()


def init(config_dir: str, cache_dir: str) -> str:
    """Prepare the core with the app's own folders. Returns the yt-dlp version."""
    global _store
    yt.set_extractor(ytdlp_api.extract)
    _store = Store(Path(config_dir), Path(cache_dir))
    return ytdlp_api.version()


def _s() -> Store:
    if _store is None:
        raise RuntimeError("pyusic.core.api.init() was not called")
    return _store


def _run(coro):
    return asyncio.run(coro)


def _tracks(tracks: list[Track]) -> list[dict]:
    s = _s()
    return [{**asdict(t), "fav": s.is_fav(t.id), "dead": s.is_dead(t.id)} for t in tracks]


def _ok(**kw) -> str:
    return json.dumps({"ok": True, **kw})


def _err(e: Exception) -> str:
    return json.dumps({"ok": False, "error": str(e) or type(e).__name__})


# ---- catalog ----

def search(query: str, n: int = 30) -> str:
    try:
        return _ok(tracks=_tracks(_run(yt.search(query, n))))
    except YtError as e:
        return _err(e)


def radio(track_id: str, n: int = 50) -> str:
    try:
        return _ok(tracks=_tracks(_run(yt.radio(track_id, n))))
    except YtError as e:
        return _err(e)


def playlist(url: str) -> str:
    """Tracks of a YouTube playlist/video URL. Cached on disk: a failing network falls back to the cached copy."""
    s = _s()
    try:
        title, tracks = _run(yt.fetch_playlist(url))
        s.save_cached(url, tracks)
        return _ok(title=title, tracks=_tracks(tracks))
    except YtError as e:
        cached = s.load_cached(url)
        if cached:
            return _ok(title=url, tracks=_tracks(cached[0]), stale=True)
        return _err(e)


def cached_playlist(url: str) -> str:
    c = _s().load_cached(url)
    return _ok(tracks=_tracks(c[0]), at=c[1]) if c else _ok(tracks=[], at=0)


def resolve(track_id: str, mode: str = "auto") -> str:
    """The stream to play for a track: {url, user_agent, kind}. Kotlin calls this right before a track starts.
    mode: auto (direct Opus, HLS if its URL looks refused), opus, hls. Also returns the HLS alternative."""
    res = _cache.get(track_id)
    if res is None:
        res = _run(yt.resolve(Track(id=track_id, title="")))
        if res is not None:
            _cache.put(track_id, res)
    choice = yt.choose(res, mode) if res is not None else None
    if choice is None:
        return _err(YtError("no playable audio stream"))
    stream, kind = choice
    out = {"url": stream.url, "user_agent": stream.user_agent, "kind": kind}
    if kind == "opus" and res.hls:
        out["hls"] = {"url": res.hls.url, "user_agent": res.hls.user_agent}
    return _ok(**out)


def forget_stream(track_id: str) -> None:
    _cache.drop(track_id)


# ---- library ----

def playlists() -> str:
    return _ok(playlists=_s().playlists)


def add_playlist(name: str, url: str) -> str:
    return _ok(index=_s().add(name, url))


def remove_playlist(index: int) -> str:
    _s().remove(index)
    return _ok()


def favorites() -> str:
    return _ok(tracks=_tracks(_s().favorites))


def toggle_favorite(track_json: str) -> str:
    t = json.loads(track_json)
    track = Track(**{k: t[k] for k in ("id", "title", "channel", "duration", "topic") if k in t})
    return _ok(fav=_s().toggle_fav(track))


def report_error(track_id: str, reason: str) -> str:
    """Kotlin tells us a track failed. Permanent reasons (private, removed, region...) mark it dead."""
    reason = describe_error([reason])      # raw text (yt-dlp, ExoPlayer) -> one of the known reasons
    dead = is_permanent(reason)
    if dead:
        _s().mark_dead(track_id, reason)
    return _ok(dead=dead, reason=reason)


def report_played(track_id: str) -> None:
    _s().revive(track_id)


def setting(key: str, default: str = "") -> str:
    v = _s().settings.get(key, default)
    return json.dumps(v)


def set_setting(key: str, value_json: str) -> None:
    s = _s()
    s.settings[key] = json.loads(value_json)
    s.save()


def update_hint() -> str:
    """yt-dlp is bundled in the APK: updating it means a new build (or pip at runtime, not done here)."""
    return json.dumps({"version": ytdlp_api.version(), "at": time.time()})
