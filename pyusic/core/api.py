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

from . import backup as bk
from . import discover as disc
from . import genres as gn
from . import localplaylist as lp
from . import spotify as sp
from . import stats as st
from . import video as vd
from .videolib import VideoLibrary
from . import youtube as yt
from . import ytdlp_api
from . import ytdlp_update
from .canon import lookup as canon_lookup
from .download import Downloads
from .reasons import describe_error, is_permanent
from .youtube import ResolveCache, Store, Track, YtError

_store: Store | None = None
_stats: st.Stats | None = None
_genres: gn.GenreCache | None = None
_videos: VideoLibrary | None = None
_downloads: Downloads | None = None
_ytdlp_dir = ""
_dl_progress = {"done": 0, "failed": 0, "total": 0, "running": False}
_cache = ResolveCache()
_sp_job: dict = {"state": "idle"}
_sp_cancel = False


def init(config_dir: str, cache_dir: str) -> str:
    """Prepare the core with the app's own folders. Returns the yt-dlp version."""
    global _store, _downloads, _ytdlp_dir, _stats, _genres, _videos
    base = Path(config_dir).parent
    _ytdlp_dir = str(base / "ytdlp")
    ytdlp_update.activate(_ytdlp_dir)        # a downloaded yt-dlp, if valid, takes the place of the bundled one
    yt.set_extractor(ytdlp_api.extract)
    _store = Store(Path(config_dir), Path(cache_dir))
    _downloads = Downloads(base / "offline")
    _stats = st.Stats(Path(config_dir) / "stats")
    _genres = gn.GenreCache(Path(config_dir) / "stats")
    _videos = VideoLibrary(config_dir)
    return ytdlp_api.version()


def _s() -> Store:
    if _store is None:
        raise RuntimeError("pyusic.core.api.init() was not called")
    return _store


def _run(coro):
    return asyncio.run(coro)


def _d() -> Downloads:
    if _downloads is None:
        raise RuntimeError("pyusic.core.api.init() was not called")
    return _downloads


def _as_track(t: dict) -> Track:
    return Track(**{k: t[k] for k in ("id", "title", "channel", "duration", "topic") if k in t})


def _tracks(tracks: list[Track]) -> list[dict]:
    s = _s()
    return [{**asdict(t), "fav": s.is_fav(t.id), "dead": s.is_dead(t.id)} for t in tracks]


def _ok(**kw) -> str:
    return json.dumps({"ok": True, **kw})


def _err(e: Exception) -> str:
    return json.dumps({"ok": False, "error": str(e) or type(e).__name__})


# ---- catalog ----

def search_more(query: str, asked: int = 30) -> str:
    """The song search again with one page more of candidates than `asked`: the front-end appends what it does not show
    yet, and passes the returned `asked` next time."""
    n = max(30, int(asked)) + _v().page_size
    r = json.loads(search(query, n))
    if r["ok"]:
        r["asked"] = n
    return json.dumps(r)


def search(query: str, n: int = 30) -> str:
    """Best match first: the artist's own channel, then the rest. With the opt-in `search_online`, the song the text
    means is looked up online in parallel (only the typed text is sent) and sharpens the order."""
    s = _s()
    blocked = s.settings.get("blocked_channels", [])
    try:
        if s.settings.get("search_online", False):
            return _ok(tracks=_tracks(_run(_search_online(query, n, blocked))))
        return _ok(tracks=_tracks(_run(yt.search(query, n, None, blocked))))
    except YtError as e:
        return _err(e)


async def _search_online(query: str, n: int, blocked) -> list[Track]:
    canon = asyncio.create_task(asyncio.to_thread(canon_lookup, query))
    entries = await yt.search_entries(query, n)
    try:
        found = await asyncio.wait_for(canon, 3)       # the hint must never hold the results back for long
    except Exception:  # noqa: BLE001 - timeout or network trouble: rank without it
        found = None
    return yt.ranked(entries, query, found, blocked)


def search_playlists(query: str, n: int = 5) -> str:
    """Albums and playlists for the query, best first (at most n): the artist's own albums (from the Releases tab of the
    official channel) first, then YouTube playlists that match. Never fails: no match or no network gives an empty list."""
    s = _s()
    blocked = s.settings.get("blocked_channels", [])
    return _ok(playlists=_run(_albums(query, n, blocked)))


async def _albums(query: str, n: int, blocked) -> list[dict]:
    from .ranking import rank_playlists, is_blocked, official_albums, infer_artist, infer_artist_weak
    out: list[dict] = []
    try:
        entries = await yt.search_entries(query, 30)
        artist = infer_artist(entries, query) or infer_artist_weak(entries, query)
        for url in (yt.channel_urls(artist) if artist else []):          # the Topic channel first, then the artist's own
            out = official_albums(await yt.channel_releases(url), query, artist, n)
            if out:
                break
    except YtError:
        pass
    if len(out) < n:
        items = await yt.search_playlists(query)
        have = {o["url"] for o in out}
        items = [i for i in items if i["url"] not in have and not is_blocked(Track("x", "", i.get("channel", "")), blocked)]
        out += rank_playlists(items, query, n - len(out))
    return out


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
    local = _d().path_for(track_id)
    if local is not None:                  # downloaded: play the file, no network
        return _ok(url=Path(local).resolve().as_uri(), user_agent="", kind="file")
    res = _cache.get(track_id)
    if res is None:
        res = _run(yt.resolve(Track(id=track_id, title="")))
        if res is not None:
            _cache.put(track_id, res)
    choice = yt.choose(res, mode) if res is not None else None
    if choice is None:           # say why (private, removed, region...): report_error turns it into a dead mark
        return _err(YtError(yt.last_failure.pop(track_id, "") or "no playable audio stream"))
    stream, kind = choice
    out = {"url": stream.url, "user_agent": stream.user_agent, "kind": kind}
    if kind == "opus" and res.hls:
        out["hls"] = {"url": res.hls.url, "user_agent": res.hls.user_agent}
    return _ok(**out)


def forget_stream(track_id: str) -> None:
    _cache.drop(track_id)


def video_resolve(video_id: str) -> str:
    """The video to play: {url (HLS master), user_agent, heights, title, channel, channel_id, duration, published, views}."""
    try:
        v = _run(vd.resolve(video_id))
    except YtError as e:
        return _err(e)
    return _ok(url=v.master_url, user_agent=v.user_agent, heights=v.heights, title=v.title, channel=v.channel,
               channel_id=v.channel_id, duration=v.duration, published=v.published, views=v.views)


def _v() -> VideoLibrary:
    if _videos is None:
        raise RuntimeError("pyusic.core.api.init() was not called")
    return _videos


def _marked(channels: list[dict]) -> list[dict]:
    return [{**c, "favorite": _v().is_favorite(c["id"])} for c in channels]


def video_search(query: str, offset: int = 0) -> str:
    """One page of results: {videos, channels, more, next}."""
    try:
        page = _run(vd.search(query, offset, _v().page_size))
    except YtError as e:
        return _err(e)
    if offset == 0:
        _v().add_search(query)
    return _ok(**{**page, "channels": _marked(page["channels"])})


def video_channel(channel_id: str, offset: int = 0) -> str:
    """One page of a channel's videos: {channel, videos, more, next}."""
    try:
        page = _run(vd.channel_page(channel_id, offset, _v().page_size))
    except YtError as e:
        return _err(e)
    saved = next((c for c in _v().channels() if c["id"] == channel_id), {})
    channel = {**page["channel"], "followers": page["channel"]["followers"] or saved.get("followers", 0)}
    return _ok(**{**page, "channel": _marked([channel])[0]})


def video_set_favorite(channel_json: str, on: bool) -> None:
    _v().set_favorite(json.loads(channel_json), bool(on))


def video_feed(refresh: bool = False) -> str:
    """The newest videos of the favorite channels. Asks YouTube when `refresh` or the cache is old, else answers at once."""
    lib = _v()
    failed = 0
    if refresh or lib.feed()["stale"]:
        ids = [c["id"] for c in lib.channels()]
        found = _run(vd.latest(ids))
        failed = len(ids) - len(found)
        if found or not ids:
            lib.set_feed(found)
        elif failed:
            return _err(YtError("the favorite channels could not be read"))
    feed = lib.feed()
    return _ok(videos=feed["videos"], at=feed["at"], failed=failed)


def video_state() -> str:
    """Everything the section shows without the network: watched videos, searches, favorites, feed and preferences."""
    v = _v()
    feed = v.feed()
    return _ok(recent=v.recent(), searches=v.searches(), quality=v.quality, channels=v.channels(),
               feed=feed["videos"], feed_stale=feed["stale"], page_size=v.page_size)


def video_set_page_size(size: int) -> None:
    _v().set_page_size(int(size))


def video_start(video_id: str, channel: str = "") -> str:
    """Where to resume this video from, and whether it should start as audio only."""
    entry = _v().entry(video_id) or {}
    return _ok(position=entry.get("position", 0), audio_only=_v().audio_only(channel or entry.get("channel", "")),
               quality=_v().quality)


def video_progress(video_json: str, position: float) -> None:
    _v().progress(json.loads(video_json), position)


def video_remove(video_id: str) -> None:
    _v().remove(video_id)


def video_remove_search(query: str = "") -> None:
    _v().remove_search(query)


def video_set_quality(quality: int) -> None:
    _v().set_quality(quality)


def video_set_audio_only(channel: str, on: bool) -> None:
    _v().set_audio_only(channel, bool(on))


# ---- library ----

def _cached_tracks(p: dict) -> list[dict]:
    """The songs last seen in a YouTube playlist (its disk cache), as dicts; [] if it was never opened."""
    c = _s().load_cached(p.get("url", "")) if p.get("url") else None
    return [asdict(t) for t in c[0]] if c else []


def playlists() -> str:
    """Every playlist: remote ones have a url, local ones (made in the app) have kind "local" and a track count."""
    out = []
    for i, p in enumerate(_s().playlists):
        local = lp.is_local(p)
        out.append({"index": i, "name": p["name"], "url": p.get("url", ""), "kind": "local" if local else "remote",
                    "count": len(p.get("tracks", [])) if local else None,
                    "cover": lp.cover_of(p) if local else lp.cover_of(p, _cached_tracks(p))})
    return _ok(playlists=out)


def add_playlist(name: str, url: str) -> str:
    return _ok(index=_s().add(name, url))


def remove_playlist(index: int) -> str:
    _s().remove(index)
    return _ok()


def _lp(call, *a):
    try:
        return _ok(result=call(_s(), *a))
    except ValueError as e:
        return _err(e)


def create_playlist(name: str) -> str:
    return _lp(lp.create, name)


def rename_playlist(index: int, name: str) -> str:
    return _lp(lp.rename, index, name)


def add_to_playlist(index: int, tracks_json: str) -> str:
    return _lp(lp.add_tracks, index, [_as_track(t) for t in json.loads(tracks_json)])


def remove_from_playlist(index: int, position: int) -> str:
    return _lp(lp.remove_track, index, position)


def move_in_playlist(index: int, src: int, dst: int) -> str:
    return _lp(lp.move_track, index, src, dst)


def local_playlist(index: int) -> str:
    try:
        return _ok(tracks=_tracks(lp.get_tracks(_s(), index)))
    except ValueError as e:
        return _err(e)


def playlist_cover_set(index: int, kind: str, ref: str = "") -> str:
    """Cover of a local playlist: kind collage (re-roll) | track (ref = track id) | file (ref = file name) | none."""
    try:
        s = _s()
        pl = s.playlists[index] if isinstance(index, int) and 0 <= index < len(s.playlists) else None
        lp.set_cover(s, index, kind, ref, None if pl is None or lp.is_local(pl) else _cached_tracks(pl))
        return _ok()
    except ValueError as e:
        return _err(e)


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


def record_played(track_json: str) -> None:
    """A track started: it joins the recent list that seeds Discover."""
    s = _s()
    disc.push_recent(s, _as_track(json.loads(track_json)))
    s.save()


def discover(refresh: bool = False, now_playing_id: str = "", n: int = 40) -> str:
    """Tracks to try that are not in the library yet. {tracks, reason, from_cache}; reason explains an empty list."""
    try:
        r = _run(disc.discover_ex(_s(), n, None, None, now_playing_id or None, refresh=refresh))
    except YtError as e:
        return _err(e)
    return _ok(tracks=_tracks(r.tracks), reason=r.reason, from_cache=r.from_cache)


def channels_blocked() -> str:
    return _ok(channels=list(_s().settings.get("blocked_channels", [])))


def channel_block(name: str) -> str:
    """Hide a channel from search results, Discover and Home. Matching ignores case, spaces and ' - Topic'/VEVO."""
    s = _s()
    name = " ".join(str(name or "").split())
    if not name:
        return _err(ValueError("no channel"))
    cur = list(s.settings.get("blocked_channels", []))
    if not any(c.casefold() == name.casefold() for c in cur):
        cur.append(name)
        s.settings["blocked_channels"] = cur[-200:]
        s.save()
    disc_cache = s.cache_dir / disc.CACHE_FILE
    disc_cache.unlink(missing_ok=True)                  # suggestions are rebuilt without it
    return _ok(channels=s.settings["blocked_channels"])


def channel_unblock(name: str) -> str:
    s = _s()
    s.settings["blocked_channels"] = [c for c in s.settings.get("blocked_channels", []) if c.casefold() != str(name).casefold()]
    s.save()
    return _ok(channels=s.settings["blocked_channels"])


def setting(key: str, default: str = "") -> str:
    v = _s().settings.get(key, default)
    return json.dumps(v)


def set_setting(key: str, value_json: str) -> None:
    s = _s()
    s.settings[key] = json.loads(value_json)
    s.save()


def update_hint() -> str:
    """Bundled yt-dlp version plus the downloaded one (if any); see ytdlp_status()."""
    return json.dumps({"version": ytdlp_api.version(), "at": time.time()})


# ---- yt-dlp self-update (applied at the next start: activate() runs in init) ----

_PROBE_VIDEO = "jNQXAC9IVRw"      # the first YouTube video: stable, always there


def _probe(path: str) -> bool:
    """Try the new yt-dlp on a real extraction without disturbing the running one."""
    import sys
    saved_path = list(sys.path)
    saved = {k: v for k, v in sys.modules.items() if k == "yt_dlp" or k.startswith("yt_dlp.")}
    with ytdlp_api.exclusive():            # no other extraction may run (or import yt_dlp) while the modules are swapped
        try:
            for k in saved:
                del sys.modules[k]
            sys.path.insert(0, path)
            info = ytdlp_api.extract_unguarded(f"https://www.youtube.com/watch?v={_PROBE_VIDEO}", flat=False)
            return bool(info and info.get("formats"))
        except Exception:
            return False
        finally:
            for k in [k for k in sys.modules if k == "yt_dlp" or k.startswith("yt_dlp.")]:
                del sys.modules[k]
            sys.modules.update(saved)
            sys.path[:] = saved_path


def ytdlp_status() -> str:
    st = ytdlp_update.status(_ytdlp_dir)
    st.update(bundled=ytdlp_api.version(), auto=bool(_s().settings.get("ytdlp_auto", True)))
    st["restart_needed"] = bool(st["active"]) and st["active"] != st["in_use"]
    return _ok(**st)


def ytdlp_update_now(force: bool = False) -> str:
    """Check for a newer yt-dlp. Without force: only if automatic updates are on and a day has passed."""
    s = _s()
    state = ytdlp_update._load_state(_ytdlp_dir)
    if not force and not (s.settings.get("ytdlp_auto", True) and ytdlp_update.check_due(state, time.time())):
        return _ok(skipped=True)
    r = ytdlp_update.update(_ytdlp_dir, probe_fn=_probe, now=time.time())
    return json.dumps({**r, "skipped": False})


# ---- offline downloads ----

def download(tracks_json: str, jobs: int = 3) -> str:
    """Blocking (run it on a worker thread). Poll download_progress() from another thread."""
    tracks = [_as_track(t) for t in json.loads(tracks_json)]
    _dl_progress.update(done=0, failed=0, total=len(tracks), running=True)

    def progress(done: int, failed: int, total: int) -> None:
        _dl_progress.update(done=done, failed=failed, total=total)

    try:
        done, failed = _d().download(tracks, progress=progress, jobs=jobs)
    finally:
        _dl_progress["running"] = False
    return _ok(done=done, failed=failed)


def download_progress() -> str:
    return _ok(**_dl_progress)


def download_cancel() -> None:
    _d().cancel()


def download_states(ids_json: str) -> str:
    d = _d()
    return _ok(states={i: d.state(i) for i in json.loads(ids_json)})


def download_remove(track_id: str) -> None:
    _d().remove(track_id)


def download_remove_all() -> None:
    _d().remove_all()


def downloads_info() -> str:
    d = _d()
    return _ok(bytes=d.used_bytes(), count=len(d.index()))


def downloads_list() -> str:
    """Downloaded tracks with metadata, newest first: [{id, title, channel, duration, topic, fav, dead, size, added}]."""
    d, s = _d(), _s()
    items = []
    for vid in d.index():
        m = d.meta(vid) or {}
        items.append({"id": vid, "title": m.get("title") or vid, "channel": m.get("channel", ""),
                      "duration": int(m.get("duration") or 0), "topic": False, "fav": s.is_fav(vid),
                      "dead": False, "size": int(m.get("size") or 0), "added": int(m.get("added") or 0)})
    items.sort(key=lambda x: (-x["added"], x["title"].lower()))
    return _ok(tracks=items)


def download_file(track_id: str) -> str:
    """Where a downloaded song is on disk, with its title: {path, title}. The front-end copies it to a public folder."""
    d = _d()
    p = d.path_for(track_id)
    if p is None:
        return _err(YtError("not downloaded"))
    m = d.meta(track_id) or {}
    return _ok(path=str(Path(p).resolve()), title=m.get("title") or track_id, channel=m.get("channel", ""))


# ---- delete everything ----

def wipe_all() -> str:
    """Deletes ALL user data: library (playlists, favorites, settings), downloaded songs, statistics, genres and caches.
    The downloaded yt-dlp update is not user data and stays. The front-end deletes what it keeps itself (cover images...)."""
    d = _d()
    n = d.remove_all()
    _st().clear()
    for f in _st().dir.glob("events.before-import-*.jsonl"):
        f.unlink(missing_ok=True)
    if _genres is not None:
        _genres.clear()
    _s().reset()
    _v().clear()
    _cache.clear()
    return _ok(downloads_removed=n)


# ---- backup ----

def backup_export() -> str:
    """The whole backup as JSON text (the front-end writes it to the file the user picked)."""
    s = _s()
    data = bk.export_data(s, stats=_st())
    s.settings["last_backup"] = data["exported_at"]
    s.save()
    return _ok(text=bk.dumps(data), name=time.strftime("pyusic-backup-%Y%m%d.json", time.localtime(data["exported_at"])),
               summary=bk.summary(data))


def backup_inspect(text: str) -> str:
    try:
        return _ok(summary=bk.summary(bk.parse(text)))
    except ValueError as e:
        return _err(e)


def backup_import(text: str, mode: str = "merge") -> str:
    try:
        return _ok(**bk.import_data(_s(), bk.parse(text), mode, stats=_st()))
    except ValueError as e:
        return _err(e)
    except (AttributeError, TypeError, KeyError):          # a damaged file that got past the checks: report it, do not crash
        return _err(ValueError("backup is damaged"))


# ---- listening statistics ----

def _st() -> st.Stats:
    if _stats is None:
        raise RuntimeError("pyusic.core.api.init() was not called")
    return _stats


def stats_record(track_json: str, ms: int, play_id: str, source: str = "") -> str:
    """Add [ms] of listening time to a track; [play_id] groups the slices of one play of one track."""
    try:
        return _ok(stored=_st().record(json.loads(track_json), int(ms), str(play_id), source))
    except (ValueError, TypeError) as e:
        return _err(e)


def stats_summary(period: str = "week", n: int = 10) -> str:
    try:
        online = bool(_s().settings.get("genres_online", False)) and _genres is not None
        stats = _st()
        # your own choice first, then what the song titles say, then the online lookup
        genre_of = (lambda a: _genres.manual(a) or stats.tag_genre(a) or _genres.get(a)) if online else None
        return _ok(**stats.summary(period, int(n), genre_of), genres_online=online)
    except ValueError as e:
        return _err(e)


def stats_flush() -> None:
    _st().flush()


def stats_remove(kind: str, key: str) -> str:
    """Remove a track ("track", video id) or an artist ("artist", name) from the statistics, e.g. played by mistake."""
    try:
        return _ok(removed=_st().remove(kind, key))
    except ValueError as e:
        return _err(e)


def stats_clear() -> str:
    _st().clear()
    genres_clear()
    return _ok()


def genres_resolve(limit: int = 8) -> str:
    """Looks up the genre of up to [limit] heard artists that are not cached yet (needs the network; no-op when switched off)."""
    if not _s().settings.get("genres_online", False) or _genres is None:
        return _ok(resolved=0, not_found=0, pending=0, stopped=False, enabled=False)
    stats = _st()
    return _ok(**_genres.resolve([x for x in stats.artists() if not stats.tag_genre(x)], int(limit)), enabled=True)


def genres_clear() -> None:
    """Forgets the looked-up genres (the user's own corrections stay)."""
    if _genres is not None:
        _genres.clear(keep_manual=True)


def genres_set(artist: str, genre: str) -> str:
    """The user's own genre for an artist ('' removes the correction)."""
    if _genres is None:
        return _err(ValueError("not ready"))
    try:
        return _ok(genre=_genres.set_manual(artist, genre))
    except ValueError as e:
        return _err(e)


# ---- Spotify import ----

def spotify_check(text: str) -> str:
    """Is this a Spotify playlist/album link? -> {spotify: bool}."""
    return _ok(spotify=sp.is_spotify_link(text))


def spotify_import(text: str, name: str = "", workers: int = 3) -> str:
    """Blocking (run it on a worker thread; poll spotify_progress() from another). Reads the Spotify list, finds each
    track on YouTube (first good result of a normal search) and saves them as a new local playlist. Cancel with
    spotify_cancel(): what was found so far is still saved."""
    global _sp_job, _sp_cancel
    from concurrent.futures import ThreadPoolExecutor
    ref = sp.parse_url(text)
    if ref is None:
        return _err(ValueError("not a Spotify link"))
    _sp_cancel = False
    _sp_job = {"state": "reading", "done": 0, "total": 0, "found": 0, "name": name.strip()}
    try:
        data = sp.fetch(*ref)
    except Exception as e:      # network, private list, changed page: one message for the UI
        _sp_job = {"state": "failed", "error": str(e) or type(e).__name__}
        return _err(e)
    blocked = _s().settings.get("blocked_channels", [])
    total = len(data.tracks)
    _sp_job.update(state="matching", total=total, name=_sp_job["name"] or data.name)
    results: list[tuple[Track | None, bool]] = [(None, False)] * total

    def work(i: int) -> None:
        if _sp_cancel:
            return
        wanted = data.tracks[i]
        results[i] = (None, False)
        for q in wanted.queries():          # next wording only when nothing relevant came back
            try:
                found = _run(yt.search(q, 8, None, blocked))
            except Exception:       # one bad search must not stop the rest
                found = []
            results[i] = sp.pick(wanted, found)
            if results[i][0] is not None or _sp_cancel:
                break
        _sp_job["done"] += 1
        _sp_job["found"] += 1 if results[i][0] else 0

    with ThreadPoolExecutor(max_workers=max(1, workers)) as pool:
        list(pool.map(work, range(total)))
    picked = [(i, t, sure) for i, (t, sure) in enumerate(results) if t is not None]
    repeated = len(picked) - len({t.id for _, t, _ in picked})        # the same song listed twice (or two entries on one video)
    if not picked:
        _sp_job = {"state": "failed", "error": "no track found"}
        return _err(ValueError("no track found"))
    try:
        index = lp.create(_s(), _sp_job["name"])
        lp.add_tracks(_s(), index, [t for _, t, _ in picked])
    except ValueError as e:
        _sp_job = {"state": "failed", "error": str(e)}
        return _err(e)
    missing = [data.tracks[i].query for i, (t, _) in enumerate(results) if t is None]
    unsure = [data.tracks[i].query for i, _, sure in picked if not sure]
    # what to double-check, kept with the playlist (local file only): songs not found, and songs matched with a doubtful video
    review = [{"state": "missing", "title": data.tracks[i].title, "artists": data.tracks[i].artists, "query": data.tracks[i].query,
               "seconds": data.tracks[i].seconds} for i, (t, _) in enumerate(results) if t is None]
    review += [{"state": "unsure", "title": data.tracks[i].title, "artists": data.tracks[i].artists, "query": data.tracks[i].query,
                "seconds": data.tracks[i].seconds, "video": {"id": t.id, "title": t.title, "channel": t.channel}}
               for i, t, sure in picked if not sure]
    _s().playlists[index]["source"] = {"kind": "spotify", "type": ref[0], "id": ref[1], "found": len(picked), "total": total,
                                       "review": review}
    _s().save()
    _sp_job = {"state": "done", "done": total, "total": total, "found": len(picked), "name": _sp_job["name"],
               "index": index, "missing": missing, "unsure": unsure, "repeated": repeated, "cancelled": _sp_cancel,
               "limited": total >= sp.EMBED_LIMIT}
    return _ok(**{k: v for k, v in _sp_job.items() if k != "state"})


def playlist_review(index: int) -> str:
    """Songs of an imported playlist that deserve a look: [{state: missing|unsure, title, artists, query, video?}]. Empty for
    other playlists."""
    s = _s()
    if not (isinstance(index, int) and 0 <= index < len(s.playlists)):
        return _err(ValueError("no such playlist"))
    return _ok(review=list(s.playlists[index].get("source", {}).get("review", [])))


def playlist_review_done(index: int, query: str) -> str:
    """The user dealt with this song (added an alternative or does not care): drop it from the review list."""
    s = _s()
    if not (isinstance(index, int) and 0 <= index < len(s.playlists)):
        return _err(ValueError("no such playlist"))
    src = s.playlists[index].get("source")
    if src:
        src["review"] = [r for r in src.get("review", []) if r.get("query") != query]
        s.save()
    return _ok(left=len(src.get("review", [])) if src else 0)


def spotify_progress() -> str:
    return _ok(**_sp_job)


def spotify_cancel() -> None:
    global _sp_cancel
    _sp_cancel = True
