"""Backup and restore of the user's data as one JSON file.

Pure functions on a `Store` (`.playlists`, `.favorites`, `.dead`, `.settings`, `.device_id`, `.save()`); files are
read and written by the caller (Android's file picker, the TUI command line). Downloaded audio is NOT included.

Format (`backup_version` 1)::

    {"app": "pyusic", "backup_version": 1, "schema_version": 1, "device_id": "...", "exported_at": 1700000000.0,
     "library": {"playlists": [...], "favorites": [...], "dead": {...}, "settings": {...}},
     "stats": {"events": [...]}}

`stats` is optional (older backups lack it; then the device's own statistics are left alone). Its events are the raw
listening log of `stats.py`.

Unknown keys of `library` are kept on import. Errors are ValueError with a short, stable message.
"""
from __future__ import annotations

import json
import shutil
import time
from dataclasses import asdict
from pathlib import Path

BACKUP_VERSION = 1
MAX_BYTES = 50 * 1024 * 1024
# device-level settings that "merge" leaves alone (the other device keeps its own taste); lists are unioned instead
_UNION_LISTS = ("recent_tracks", "search_history", "blocked_channels")


def export_data(store, now: float | None = None, stats=None) -> dict:
    data = {
        "app": "pyusic",
        "backup_version": BACKUP_VERSION,
        "schema_version": 1,
        "device_id": store.device_id,
        "exported_at": time.time() if now is None else now,
        "library": {
            "playlists": json.loads(json.dumps(store.playlists)),
            "favorites": [asdict(t) for t in store.favorites],
            "dead": dict(store.dead),
            "settings": json.loads(json.dumps(store.settings)),
        },
    }
    if stats is not None:
        data["stats"] = {"events": stats.export_events()}
    return data


def dumps(data: dict) -> str:
    return json.dumps(data, indent=2, ensure_ascii=False)


def parse(text: str) -> dict:
    """Validate a backup file's text; returns the data or raises ValueError."""
    if not isinstance(text, str) or len(text.encode("utf-8", "ignore")) > MAX_BYTES:
        raise ValueError("file too large")
    try:
        data = json.loads(text)
    except ValueError:
        raise ValueError("not a Pyusic backup") from None
    if not isinstance(data, dict) or data.get("app") != "pyusic" or not isinstance(data.get("library"), dict):
        raise ValueError("not a Pyusic backup")
    ver = data.get("backup_version")
    if not isinstance(ver, int) or isinstance(ver, bool) or ver < 1:
        raise ValueError("not a Pyusic backup")
    if ver > BACKUP_VERSION:
        raise ValueError("backup made by a newer version")
    lib = data["library"]
    if not isinstance(lib.get("playlists", []), list) or not isinstance(lib.get("favorites", []), list) \
            or not isinstance(lib.get("dead", {}), dict) or not isinstance(lib.get("settings", {}), dict):
        raise ValueError("backup is damaged")
    if not all(isinstance(p, dict) and isinstance(p.get("name"), str) for p in lib.get("playlists", [])):
        raise ValueError("backup is damaged")
    if not all(isinstance(t, dict) and isinstance(t.get("id"), str) and isinstance(t.get("title"), str) for t in lib.get("favorites", [])):
        raise ValueError("backup is damaged")
    for p in lib.get("playlists", []):
        tr = p.get("tracks", [])
        if not isinstance(tr, list) or not all(isinstance(t, dict) and isinstance(t.get("id"), str) for t in tr) \
                or not isinstance(p.get("url", ""), str) or not isinstance(p.get("modified", 0), (int, float)) \
                or isinstance(p.get("modified", 0), bool):
            raise ValueError("backup is damaged")
    if "stats" in data and not (isinstance(data["stats"], dict) and isinstance(data["stats"].get("events", []), list)):
        raise ValueError("backup is damaged")
    return data


def summary(data: dict) -> dict:
    lib = data["library"]
    pls = lib.get("playlists", [])
    local = [p for p in pls if "url" not in p]
    return {
        "playlists": len(pls),
        "local_playlists": len(local),
        "tracks": sum(len(p.get("tracks", [])) for p in local),
        "favorites": len(lib.get("favorites", [])),
        "stats_events": len((data.get("stats") or {}).get("events", [])),
        "stats_plays": sum(1 for e in (data.get("stats") or {}).get("events", []) if isinstance(e, dict) and e.get("counted")),
        "exported_at": data.get("exported_at", 0),
        "device_id": data.get("device_id", ""),
    }


def _safety_copy(store) -> str:
    """Copy library.json next to itself before it is replaced; returns the copy's path ('' if there was nothing)."""
    f = Path(store.file)
    if not f.exists():
        return ""
    dst = f.with_name(f"library.before-import-{int(time.time())}.json")
    shutil.copy2(f, dst)
    old = sorted(f.parent.glob("library.before-import-*.json"))
    for p in old[:-3]:                      # keep the three newest
        p.unlink(missing_ok=True)
    return str(dst)


def _same(a: dict, b: dict) -> bool:
    return ("url" in a and a.get("url") == b.get("url")) or ("url" not in a and "url" not in b and a.get("name") == b.get("name"))



def import_data(store, data: dict, mode: str = "merge", stats=None) -> dict:
    """Apply a validated backup. mode 'replace' (after a safety copy) or 'merge'. Returns counts and the safety copy."""
    if mode not in ("merge", "replace"):
        raise ValueError("invalid mode")
    from .youtube import Track
    lib = data["library"]
    safety = _safety_copy(store)
    new_pl = new_fav = 0
    if mode == "replace":
        store.playlists = json.loads(json.dumps(lib.get("playlists", [])))
        store.favorites = [Track(**{k: v for k, v in t.items() if k in Track.__dataclass_fields__}) for t in lib.get("favorites", [])]
        store.dead = {str(k): str(v) for k, v in lib.get("dead", {}).items()}
        store.settings.update(lib.get("settings", {}))
        new_pl, new_fav = len(store.playlists), len(store.favorites)
    else:
        for p in lib.get("playlists", []):
            mine = next((q for q in store.playlists if _same(q, p)), None)
            if mine is None:
                store.playlists.append(json.loads(json.dumps(p)))
                new_pl += 1
            elif "url" not in p:                       # local: union of tracks; the newer name/modified wins
                have = {t.get("id") for t in mine.get("tracks", [])}
                extra = [t for t in p.get("tracks", []) if t.get("id") not in have]
                if extra:
                    mine.setdefault("tracks", []).extend(json.loads(json.dumps(extra)))
                    mine["modified"] = max(float(mine.get("modified", 0) or 0), float(p.get("modified", 0) or 0))
        have_fav = {t.id for t in store.favorites}
        for t in lib.get("favorites", []):
            if t.get("id") not in have_fav:
                store.favorites.append(Track(**{k: v for k, v in t.items() if k in Track.__dataclass_fields__}))
                have_fav.add(t["id"])
                new_fav += 1
        for k, v in lib.get("dead", {}).items():
            store.dead.setdefault(str(k), str(v))
        for key in _UNION_LISTS:                       # other settings stay as they are on this device
            theirs, mine_l = lib.get("settings", {}).get(key), store.settings.get(key)
            if isinstance(theirs, list):
                cur = mine_l if isinstance(mine_l, list) else []
                seen = {json.dumps(x, sort_keys=True) for x in cur}
                store.settings[key] = cur + [x for x in theirs if json.dumps(x, sort_keys=True) not in seen]
                if key == "search_history":
                    store.settings[key] = store.settings[key][:20]
    store.save()
    new_ev = 0
    if stats is not None and "stats" in data:
        new_ev = stats.import_events(data["stats"].get("events", []), mode)
    return {"playlists_added": new_pl, "favorites_added": new_fav, "stats_added": new_ev, "safety_copy": safety, "mode": mode}
