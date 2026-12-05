"""Self-updater for yt-dlp (Android: the APK ships an old copy, the app fetches the official zipapp).

Standard library only. The flow of `update()`:
  1. download SHA2-256SUMS and `yt-dlp` (the official single-file zipapp) through an injectable `fetch(url) -> bytes`;
  2. verify the SHA-256 BEFORE touching the bytes in any other way (no code is run or imported before that);
  3. read the version from the zip itself (`yt_dlp/version.py`, parsed as text), validate it with a strict regex
     (it becomes a directory name, so remote data never builds a path unchecked);
  4. save atomically to `base_dir/<version>/yt-dlp` (temp file + rename), run `probe_fn(path)`;
  5. only if the probe passes, record it as active in `base_dir/state.json`; otherwise delete it (rollback).
At most 2 versions are kept (active + previous). `activate()` puts the active file at the head of sys.path.
"""
from __future__ import annotations

import hashlib
import io
import json
import os
import re
import shutil
import ssl
import sys
import urllib.request
import zipfile
from typing import Callable

BASE_URL = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/"
BINARY = "yt-dlp"
SUMS = "SHA2-256SUMS"
STATE_FILE = "state.json"
VERSION_RE = re.compile(r"^\d{4}\.\d{1,2}\.\d{1,2}(\.\d+)?$")
MAX_BYTES = 64 * 1024 * 1024
DAY = 86400

_active_version: str | None = None


# --- helpers ---------------------------------------------------------------

def _ssl_context() -> ssl.SSLContext:
    try:
        import certifi  # present on Android (Chaquopy), optional elsewhere
        return ssl.create_default_context(cafile=certifi.where())
    except Exception:
        return ssl.create_default_context()


def default_fetch(url: str) -> bytes:
    """HTTPS GET with a size cap. Raises on any error, including a truncated body."""
    if not url.startswith("https://"):
        raise ValueError("only https URLs are allowed")
    req = urllib.request.Request(url, headers={"User-Agent": "pyusic-ytdlp-update"})
    with urllib.request.urlopen(req, timeout=60, context=_ssl_context()) as r:
        data = r.read(MAX_BYTES + 1)
        want = r.headers.get("Content-Length")
    if len(data) > MAX_BYTES:
        raise ValueError("download too large")
    if want and want.isdigit() and int(want) != len(data):
        raise ValueError("truncated download")
    return data


def valid_version(v) -> bool:
    return isinstance(v, str) and VERSION_RE.match(v) is not None


def _vkey(v: str) -> tuple:
    return tuple(int(x) for x in v.split("."))


def _sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _load_state(base_dir: str) -> dict:
    try:
        with open(os.path.join(base_dir, STATE_FILE), encoding="utf-8") as f:
            d = json.load(f)
        if isinstance(d, dict):
            return d
    except (OSError, ValueError):
        pass
    return {}


def _atomic_write(path: str, data: bytes) -> None:
    tmp = path + ".tmp"
    try:
        with open(tmp, "wb") as f:
            f.write(data)
            f.flush()
            os.fsync(f.fileno())
        os.replace(tmp, path)
    finally:
        if os.path.exists(tmp):
            os.unlink(tmp)


def _save_state(base_dir: str, state: dict) -> None:
    keys = ("active", "previous", "sha256", "checked_at", "last_error")
    out = {k: state.get(k) for k in keys}
    _atomic_write(os.path.join(base_dir, STATE_FILE), json.dumps(out).encode("utf-8"))


def _version_of_zip(blob: bytes) -> str | None:
    """Read `__version__` from yt_dlp/version.py inside the zipapp, as text (nothing is imported or run)."""
    try:
        with zipfile.ZipFile(io.BytesIO(blob)) as z:
            src = z.read("yt_dlp/version.py").decode("utf-8", "replace")
    except (zipfile.BadZipFile, KeyError, OSError):
        return None
    m = re.search(r"^__version__\s*=\s*['\"]([^'\"]+)['\"]", src, re.M)
    return m.group(1) if m else None


def _sums_hash(sums: str, name: str) -> str | None:
    for line in sums.splitlines():
        parts = line.split()
        if len(parts) == 2 and parts[1].lstrip("*") == name and re.fullmatch(r"[0-9a-fA-F]{64}", parts[0]):
            return parts[0].lower()
    return None


def _vpath(base_dir: str, version: str) -> str:
    return os.path.join(base_dir, version, BINARY)


def _prune(base_dir: str, keep: set) -> None:
    """Delete every version directory (name matching VERSION_RE) not in `keep`."""
    try:
        names = os.listdir(base_dir)
    except OSError:
        return
    for n in names:
        p = os.path.join(base_dir, n)
        if valid_version(n) and n not in keep and os.path.isdir(p):
            shutil.rmtree(p, ignore_errors=True)


# --- public API ------------------------------------------------------------

def check_due(state: dict, now: float, interval: float = DAY) -> bool:
    """True when the last check (`checked_at`) is missing, older than `interval`, or in the future (clock changed)."""
    t = (state or {}).get("checked_at")
    if not isinstance(t, (int, float)) or isinstance(t, bool):
        return True
    return now < t or now - t >= interval


def update(base_dir: str, fetch: Callable[[str], bytes] | None = None,
           probe_fn: Callable[[str], object] | None = None, now: float = 0) -> dict:
    """Download, verify, probe and activate the latest yt-dlp. Never raises; returns
    {"ok": bool, "updated": bool, "version": str|None, "error": str|None}. On any failure the active version is untouched."""
    fetch = fetch or default_fetch
    os.makedirs(base_dir, exist_ok=True)
    state = _load_state(base_dir)
    state["checked_at"] = now
    created: str | None = None
    try:
        sums = fetch(BASE_URL + SUMS).decode("utf-8", "replace")
        want = _sums_hash(sums, BINARY)
        if want is None:
            raise ValueError("no checksum line for yt-dlp")
        blob = fetch(BASE_URL + BINARY)
        if not isinstance(blob, (bytes, bytearray)) or not blob:
            raise ValueError("empty download")
        blob = bytes(blob)
        if _sha256(blob) != want:
            raise ValueError("SHA-256 mismatch")
        version = _version_of_zip(blob)
        if not valid_version(version):
            raise ValueError("invalid or missing version")
        active = state.get("active")
        if valid_version(active):
            if _vkey(version) == _vkey(active):
                state["last_error"] = None
                _save_state(base_dir, state)
                return {"ok": True, "updated": False, "version": active, "error": None}
            if _vkey(version) < _vkey(active):
                raise ValueError("release older than the active version")
        vdir = os.path.join(base_dir, version)
        existed = os.path.isdir(vdir)
        os.makedirs(vdir, exist_ok=True)
        if not existed:
            created = vdir
        path = _vpath(base_dir, version)
        _atomic_write(path, blob)
        if probe_fn is not None:
            ok = probe_fn(path)
            if ok is False:
                raise ValueError("probe failed")
        created = None
        old = state.get("active") if valid_version(state.get("active")) else None
        state.update(previous=old, active=version, sha256=want, last_error=None)
        _save_state(base_dir, state)
        _prune(base_dir, {v for v in (version, old) if v})
        return {"ok": True, "updated": True, "version": version, "error": None}
    except Exception as e:  # rollback: nothing activated
        if created:
            shutil.rmtree(created, ignore_errors=True)
        err = f"{type(e).__name__}: {e}"[:300]
        state["last_error"] = err
        try:
            _save_state(base_dir, state)
        except OSError:
            pass
        return {"ok": False, "updated": False, "version": state.get("active"), "error": err}


def activate(base_dir: str, reload: bool = False) -> str | None:
    """Put the active downloaded yt-dlp at the head of sys.path. Returns its path, or None (the bundled yt-dlp stays)."""
    global _active_version
    state = _load_state(base_dir)
    version = state.get("active")
    if not valid_version(version):
        return None
    path = _vpath(base_dir, version)
    try:
        with open(path, "rb") as f:
            blob = f.read(MAX_BYTES + 1)
    except OSError:
        return None
    want = state.get("sha256")
    if len(blob) > MAX_BYTES or not isinstance(want, str) or _sha256(blob) != want:
        return None
    if _version_of_zip(blob) != version:
        return None
    if reload:
        for name in [m for m in sys.modules if m == "yt_dlp" or m.startswith("yt_dlp.")]:
            del sys.modules[name]
    while path in sys.path:
        sys.path.remove(path)
    sys.path.insert(0, path)
    _active_version = version
    return path


def current_version(base_dir: str | None = None) -> str | None:
    """Version activated in this process, or (with base_dir) the one recorded as active on disk."""
    if base_dir is not None:
        v = _load_state(base_dir).get("active")
        return v if valid_version(v) else None
    return _active_version


def status(base_dir: str) -> dict:
    s = _load_state(base_dir)
    v = s.get("active")
    return {
        "active": v if valid_version(v) else None,
        "in_use": _active_version,
        "checked_at": s.get("checked_at"),
        "last_error": s.get("last_error"),
    }
