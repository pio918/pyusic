"""Discover ("suggested tracks"): new music, not tied to the playlists the user already has.

Seeds = now playing + recent listens + favorites (2-3 of them, random or rotating). YouTube's radio gives
candidates for each seed; what is already in the library, recently played, dead or local is dropped, and the
rest is interleaved seed by seed. The result is cached on disk (JSON) and used as a fallback when the
network fails. Pure Python, no UI imports.

Recent listens are read from `store.settings["recent_tracks"]` (newest first; track dicts or bare ids) or
passed as `recent=`; `push_recent` keeps that list up to date."""
from __future__ import annotations

import json
import random
import time
from dataclasses import asdict, dataclass
from pathlib import Path

from . import youtube
from .youtube import Store, Track, YtError

CACHE_FILE = "discover.json"
CACHE_TTL_HOURS = 6.0
SEEDS = 3
RECENT_KEY = "recent_tracks"
RECENT_LIMIT = 50
RADIO_N = 50

# reason codes (the UI maps them to text)
NO_SEEDS = "no_seeds"          # nothing played and no favorites: nothing to base suggestions on
NETWORK = "network"            # the network failed and there is no cache
ALL_KNOWN = "all_known"        # everything suggested is already known
FROM_CACHE = "from_cache"      # network failed, the (possibly old) cache was used


@dataclass
class DiscoverResult:
    tracks: list[Track]
    reason: str = ""           # "" when all is well
    from_cache: bool = False
    seeds: list[str] | None = None


def push_recent(store: Store, track: Track, limit: int = RECENT_LIMIT) -> None:
    """Remember `track` as the latest listen (newest first, no duplicates). Does not save the store."""
    if track.is_local_file:
        return
    items = [t for t in store.settings.get(RECENT_KEY, []) if _id_of(t) != track.id]
    store.settings[RECENT_KEY] = [asdict(track), *items][:limit]


def _id_of(x) -> str:
    return x.get("id", "") if isinstance(x, dict) else str(x or "")


def _recent_ids(store: Store, recent) -> list[str]:
    src = recent if recent is not None else store.settings.get(RECENT_KEY, [])
    out: list[str] = []
    for x in src or []:
        i = x.id if isinstance(x, Track) else _id_of(x)
        if i and i not in out:
            out.append(i)
    return out


def _library_ids(store: Store) -> set[str]:
    """Every id in any playlist (remote ones via their cached list, local ones inline) and in favorites."""
    ids = {t.id for t in store.favorites}
    for p in store.playlists:
        for t in p.get("tracks") or []:
            if isinstance(t, dict) and t.get("id"):
                ids.add(t["id"])
        url = p.get("url")
        if url:
            cached = store.load_cached(url)
            if cached:
                ids.update(t.id for t in cached[0])
    return ids


def pick_seeds(store: Store, rng: random.Random, now_playing_id: str | None = None,
               recent=None, count: int = SEEDS) -> list[str]:
    """Up to `count` seed ids: now playing first, then recents and favorites alternately (random order)."""
    seeds: list[str] = []
    if now_playing_id and not now_playing_id.startswith("local:"):
        seeds.append(now_playing_id)
    rec = [i for i in _recent_ids(store, recent) if not i.startswith("local:")]
    fav = [t.id for t in store.favorites if not t.is_local_file]
    rng.shuffle(rec)
    rng.shuffle(fav)
    while len(seeds) < count and (rec or fav):     # no favorites: it keeps drawing from the history
        for pool in (rec, fav):
            while pool and len(seeds) < count:
                i = pool.pop()
                if i not in seeds:
                    seeds.append(i)
                    break
    return seeds


def _interleave(lists: list[list[Track]], rng: random.Random) -> list[Track]:
    for l in lists:
        rng.shuffle(l)
    out: list[Track] = []
    for i in range(max((len(l) for l in lists), default=0)):
        out.extend(l[i] for l in lists if i < len(l))
    return out


def _keep(store: Store, t: Track, known: set[str]) -> bool:
    from .ranking import is_blocked, looks_like_repost
    return not (t.is_local_file or t.id in known or store.is_dead(t.id)
                or is_blocked(t, store.settings.get("blocked_channels", [])) or looks_like_repost(t))


def _dedup(tracks: list[Track]) -> list[Track]:
    seen: set[str] = set()
    return [t for t in tracks if not (t.id in seen or seen.add(t.id))]


def _read_cache(path: Path) -> tuple[float, list[Track]] | None:
    try:
        data = json.loads(path.read_text())
        return float(data["at"]), [Track(**t) for t in data["tracks"]]
    except (OSError, ValueError, TypeError, KeyError):
        return None


def _write_cache(path: Path, at: float, tracks: list[Track]) -> None:
    try:
        tmp = path.with_suffix(".tmp")
        tmp.write_text(json.dumps({"at": at, "tracks": [asdict(t) for t in tracks]}))
        tmp.replace(path)
    except OSError:
        pass


async def discover_ex(store: Store, n: int = 40, rng: random.Random | None = None, radio_fn=None,
                      now_playing_id: str | None = None, recent=None, refresh: bool = False,
                      ttl_hours: float = CACHE_TTL_HOURS, clock=time.time) -> DiscoverResult:
    """Suggestions plus the reason when there are none. `refresh=True` ignores a fresh cache."""
    radio_fn = radio_fn or youtube.radio
    rng = rng or random.Random()
    path = store.cache_dir / CACHE_FILE
    now = clock()
    known = _library_ids(store) | set(_recent_ids(store, recent)) | ({now_playing_id} if now_playing_id else set())

    def from_cache(cached, reason: str) -> DiscoverResult:
        tracks = [t for t in cached[1] if _keep(store, t, known)][:n]     # filter again: the library moves on
        return DiscoverResult(tracks, reason if tracks else ALL_KNOWN, True)

    cached = _read_cache(path)
    if cached and not refresh and now - cached[0] <= ttl_hours * 3600:
        res = from_cache(cached, "")
        if res.tracks:
            return res

    seeds = pick_seeds(store, rng, now_playing_id, recent)
    if not seeds:
        return DiscoverResult([], NO_SEEDS, False, [])
    known |= set(seeds)

    lists: list[list[Track]] = []
    errors = 0
    for s in seeds:
        try:
            got = await radio_fn(s, RADIO_N)
        except YtError:
            errors += 1
            continue
        lists.append(_dedup([t for t in got if _keep(store, t, known)]))
    if errors == len(seeds):                        # network down: stale cache beats nothing
        if cached:
            return from_cache(cached, FROM_CACHE)
        return DiscoverResult([], NETWORK, False, seeds)

    tracks = _dedup(_interleave(lists, rng))
    if not tracks:
        return DiscoverResult([], ALL_KNOWN, False, seeds)
    _write_cache(path, now, tracks)
    return DiscoverResult(tracks[:n], "", False, seeds)


async def discover(store: Store, n: int = 40, rng: random.Random | None = None, radio_fn=None,
                   now_playing_id: str | None = None, **kw) -> list[Track]:
    """New tracks to try, never ones already in the library. [] when there is nothing (see discover_ex)."""
    return (await discover_ex(store, n, rng, radio_fn, now_playing_id, **kw)).tracks
