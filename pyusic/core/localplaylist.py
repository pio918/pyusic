"""Local playlists: created in the app, no YouTube URL.

They live in `Store.playlists` next to the remote ones (`{name, url}`). A local playlist is
`{name, tracks: [{id, title, channel, duration, topic}], modified}` and has NO `url` key: that is
how the two kinds are told apart. `schema_version` stays 1 (only a new kind of entry is added).

Pure functions on a `Store` (anything with `.playlists: list[dict]` and `.save()`). Every change
saves, which also bumps the library `modified`. Remote entries and unknown keys are never touched.
All errors are ValueError (bad name / index), so api.py can map them to a JSON error.
"""
from __future__ import annotations

import time
from dataclasses import asdict, is_dataclass


def is_local(p: dict) -> bool:
    return "url" not in p


def _check(store, index: int, *, local: bool = False) -> dict:
    if not isinstance(index, int) or isinstance(index, bool) or not 0 <= index < len(store.playlists):
        raise ValueError(f"invalid playlist index: {index!r}")
    p = store.playlists[index]
    if local and not is_local(p):
        raise ValueError("not a local playlist")
    return p


def _name(store, name: str, skip: int | None = None) -> str:
    name = (name or "").strip() if isinstance(name, str) else ""
    if not name:
        raise ValueError("empty name")
    low = name.casefold()
    for i, p in enumerate(store.playlists):
        if i != skip and str(p.get("name", "")).strip().casefold() == low:
            raise ValueError(f"name already used: {name}")
    return name


def _track(t) -> dict:
    d = asdict(t) if is_dataclass(t) and not isinstance(t, type) else dict(t)
    if not isinstance(d.get("id"), str) or not d["id"]:
        raise ValueError("track without id")
    d.setdefault("title", "")
    d.setdefault("channel", "")
    d.setdefault("duration", 0)
    d.setdefault("topic", False)
    return d


def _touch(p: dict) -> None:
    p["modified"] = time.time()


def create(store, name: str) -> int:
    """New empty local playlist at the end; returns its index."""
    name = _name(store, name)
    store.playlists.append({"name": name, "tracks": [], "modified": time.time()})
    store.save()
    return len(store.playlists) - 1


def rename(store, index: int, name: str) -> None:
    p = _check(store, index, local=True)
    p["name"] = _name(store, name, skip=index)
    _touch(p)
    store.save()


def delete(store, index: int) -> None:
    _check(store, index, local=True)
    store.playlists.pop(index)
    store.save()


def add_tracks(store, index: int, tracks) -> int:
    """Append tracks (Track or dict), skipping ids already present (also repeated in `tracks`).
    Returns how many were added."""
    p = _check(store, index, local=True)
    new = [_track(t) for t in tracks]
    have = {t.get("id") for t in p["tracks"]}
    added = 0
    for d in new:
        if d["id"] not in have:
            p["tracks"].append(d)
            have.add(d["id"])
            added += 1
    if added:
        _touch(p)
        store.save()
    return added


def remove_track(store, index: int, position: int) -> None:
    p = _check(store, index, local=True)
    if not isinstance(position, int) or isinstance(position, bool) or not 0 <= position < len(p["tracks"]):
        raise ValueError(f"invalid track position: {position!r}")
    p["tracks"].pop(position)
    _touch(p)
    store.save()


def move_track(store, index: int, src: int, dst: int) -> None:
    """Move the track at `src` so it ends up at position `dst`."""
    p = _check(store, index, local=True)
    n = len(p["tracks"])
    for v in (src, dst):
        if not isinstance(v, int) or isinstance(v, bool) or not 0 <= v < n:
            raise ValueError(f"invalid track position: {v!r}")
    if src == dst:
        return
    p["tracks"].insert(dst, p["tracks"].pop(src))
    _touch(p)
    store.save()


def list_summaries(store) -> list[dict]:
    """One `{index, name, kind: "local"|"remote", count}` per playlist (remote count is None: not cached here)."""
    out = []
    for i, p in enumerate(store.playlists):
        local = is_local(p)
        out.append({"index": i, "name": p.get("name", ""), "kind": "local" if local else "remote",
                    "count": len(p.get("tracks", [])) if local else None})
    return out


def get_tracks(store, index: int) -> list:
    """Tracks of a local playlist as `Track` objects (copies)."""
    from .youtube import Track
    p = _check(store, index, local=True)
    fields = set(Track.__dataclass_fields__)
    return [Track(**{k: v for k, v in t.items() if k in fields}) for t in p["tracks"]]


# ---- covers ----
# `cover` on a local playlist: {"kind": "collage"|"track"|"file"|"none", "ref": str, "seed": int}. No key = automatic collage.
# "track": ref is a track id of the playlist. "file": ref is a file name the front-end saved (the core never touches files).
COVER_KINDS = ("collage", "track", "file", "none")


def set_cover(store, index: int, kind: str, ref: str = "", tracks: list | None = None) -> dict | None:
    """Sets the cover of playlist [index] (local, or a YouTube one: then [tracks] are its cached songs). 'collage' re-rolls
    the random pick (new seed). Returns the cover."""
    import random
    p = _check(store, index)
    if kind not in COVER_KINDS:
        raise ValueError(f"invalid cover kind: {kind!r}")
    if kind == "track" and not any(t.get("id") == ref for t in (p.get("tracks", []) if tracks is None else tracks)):
        raise ValueError("track not in the playlist")
    if kind == "file" and not (isinstance(ref, str) and ref and "/" not in ref and ".." not in ref):
        raise ValueError("invalid file name")
    cover = {"kind": kind, "ref": ref if kind in ("track", "file") else "", "seed": random.randrange(1 << 30)}
    p["cover"] = cover
    _touch(p)
    store.save()
    return cover


def cover_of(p: dict, tracks: list | None = None) -> dict:
    """What to draw for a local playlist: {"kind": "none"|"file"|"tracks", "file": str, "tracks": [{id, topic}]}.
    For kind "file", 'tracks' is what to draw if the file is gone (a backup restores the playlist, not the image).
    'tracks' holds 1 track (single cover) or 4 (2x2 grid); with fewer than 4 distinct tracks a collage is just the first one."""
    import random
    c = p.get("cover") if isinstance(p.get("cover"), dict) else {}
    kind = c.get("kind", "collage")
    tracks = [t for t in (p.get("tracks", []) if tracks is None else tracks) if isinstance(t, dict) and t.get("id")]
    pick = lambda t: {"id": t["id"], "topic": bool(t.get("topic"))}
    if kind == "none" or not tracks:
        return {"kind": "none", "file": "", "tracks": []}
    if kind == "track":
        t = next((t for t in tracks if t["id"] == c.get("ref")), tracks[0])
        return {"kind": "tracks", "file": "", "tracks": [pick(t)]}
    seed = c.get("seed", sum(map(ord, str(p.get("name", "")))))
    uniq = list({t["id"]: t for t in tracks}.values())
    pics = [pick(uniq[0])] if len(uniq) < 4 else [pick(t) for t in random.Random(seed).sample(uniq, 4)]
    if kind == "file" and c.get("ref"):               # 'tracks' is the fallback when the file is missing (e.g. after a restore)
        return {"kind": "file", "file": c["ref"], "tracks": pics}
    return {"kind": "tracks", "file": "", "tracks": pics}
