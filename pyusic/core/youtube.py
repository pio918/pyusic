"""YouTube access (via yt-dlp), thumbnails, and on-disk storage."""
from __future__ import annotations

import asyncio
import hashlib
import json
import os
import re
import threading
import time
import uuid
import urllib.request
from dataclasses import asdict, dataclass
from pathlib import Path
from urllib.parse import parse_qs, urlparse


CONFIG_DIR = Path(os.environ.get("XDG_CONFIG_HOME", Path.home() / ".config")) / "pyusic"
CACHE_DIR = Path(os.environ.get("XDG_CACHE_HOME", Path.home() / ".cache")) / "pyusic"


_EMOJI = re.compile(
    "[\U0001F000-\U0001FAFF\u2600-\u27BF\u2300-\u23FF\u2B00-\u2BFF\u2190-\u21FF\u2900-\u297F"
    "\uFE00-\uFE0F\u200D\u20E3\u00A9\u00AE\u203C\u2049\u2122\u2139\u3030\u303D\U000E0000-\U000E007F]"
)


def clean(text: str) -> str:
    """Strip emoji (and their joiners) from titles; keep letters, accents, CJK, punctuation."""
    text = _EMOJI.sub("", text)
    return re.sub(r"\s{2,}", " ", text).strip(" -|\u2022") or text.strip()


class YtError(Exception):
    pass


@dataclass
class Track:
    id: str
    title: str
    channel: str = ""
    duration: int = 0
    topic: bool = False      # auto-generated "Artist - Topic" channel: the official audio

    @property
    def media_title(self) -> str:
        """What media keys / notifications show. mpv only gets the artist from yt-dlp's own hook,
        which pre-resolved streams skip, so the channel is folded into the title when it adds something."""
        if not self.channel or self.channel.lower() in self.title.lower():
            return self.title
        return f"{self.title} · {self.channel}"

    @property
    def is_local_file(self) -> bool:
        return self.id.startswith("local:")

    @property
    def url(self) -> str:
        if self.is_local_file:
            return self.id[6:]
        return f"https://www.youtube.com/watch?v={self.id}"


# --------------------------------------------------------------------------- yt-dlp


# Port: a blocking `extractor(url, flat, playlist_end) -> dict | None` replaces the yt-dlp binary
# (Android has no executable; it runs yt_dlp as a library, see ytdlp_api.py).
_extractor = None


def set_extractor(fn) -> None:
    global _extractor
    _extractor = fn


async def _ytdlp_json(url: str, playlist_end: int | None = None) -> dict:
    if _extractor is not None:
        try:
            data = await asyncio.to_thread(_extractor, url, True, playlist_end)
        except Exception as e:  # noqa: BLE001 - whatever the library raises becomes a user message
            raise YtError(str(e).removeprefix("ERROR: ").splitlines()[-1][:200] or "yt-dlp failed") from None
        if not isinstance(data, dict):
            raise YtError("yt-dlp returned nothing")
        return data
    extra = ["--playlist-end", str(playlist_end)] if playlist_end else []
    try:
        proc = await asyncio.create_subprocess_exec(
            "yt-dlp", "--no-warnings", "--ignore-errors", "-J", "--flat-playlist", *extra, url,
            stdin=asyncio.subprocess.DEVNULL,
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.PIPE,
        )
    except FileNotFoundError:
        raise YtError("yt-dlp is not installed") from None
    out, err = await proc.communicate()
    try:
        data = json.loads(out) if out.strip() else None
    except ValueError:
        data = None
    if not isinstance(data, dict):
        lines = [l for l in err.decode(errors="replace").splitlines() if l.strip()]
        raise YtError(lines[-1].removeprefix("ERROR: ") if lines else "yt-dlp returned nothing")
    return data


@dataclass
class Stream:
    url: str
    user_agent: str            # http_headers["User-Agent"] of the format, "" if absent


@dataclass
class Resolution:
    opus: Stream | None        # best direct audio format (https), the last one yt-dlp lists
    hls: Stream | None         # best HLS audio format (m3u8*), the last one yt-dlp lists
    at: float                  # time.time() of the resolution

    @property
    def opus_refused(self) -> bool:
        """YouTube refuses direct URLs carrying the `spc` parameter (403), so HLS is the way in."""
        if self.opus is None:
            return False
        return "spc" in parse_qs(urlparse(self.opus.url).query)


def _stream(f: dict) -> Stream:
    return Stream(f["url"], (f.get("http_headers") or {}).get("User-Agent", ""))


def pick_streams(data: dict) -> Resolution | None:
    """Best direct and HLS audio URLs from `yt-dlp -J` output (no -f), or None if neither exists."""
    if not isinstance(data, dict):        # yt-dlp prints `null` for a video it cannot extract
        return None
    direct: Stream | None = None
    hls: Stream | None = None
    for f in data.get("formats") or []:
        url = f.get("url") or ""
        if f.get("vcodec") != "none" or not url.startswith("http") or f.get("protocol") == "mhtml":
            continue                                   # video, storyboard or unusable URL
        proto = f.get("protocol") or ""
        if proto.startswith("m3u8"):
            hls = _stream(f)                           # HLS audio has acodec None: allowed
        elif proto == "https" and f.get("acodec") not in (None, "none"):
            direct = _stream(f)
    if direct is None and hls is None:
        return None
    return Resolution(direct, hls, time.time())


def choose(res: Resolution, mode: str) -> tuple[Stream, str] | None:
    """Which stream to play for `mode` ("auto", "opus" or "hls"), and its kind ("opus" or "hls")."""
    opus = (res.opus, "opus") if res.opus is not None else None
    hls = (res.hls, "hls") if res.hls is not None else None
    if mode == "hls":
        order = [hls, opus]
    elif mode == "opus":
        order = [opus, hls]
    else:                                              # "auto" (and any unknown mode)
        order = [opus, hls] if not res.opus_refused else [hls, opus]
    return next((c for c in order if c is not None), None)


last_failure: dict[str, str] = {}      # track id -> raw error text of its last failed resolve (api.resolve reports it)


async def resolve(track: Track) -> Resolution | None:
    if _extractor is not None:
        try:
            last_failure.pop(track.id, None)
            return pick_streams(await asyncio.to_thread(_extractor, track.url, False, None))
        except Exception as e:  # noqa: BLE001
            last_failure[track.id] = str(e)[:300]
            while len(last_failure) > 64:
                del last_failure[next(iter(last_failure))]
            return None
    try:
        proc = await asyncio.create_subprocess_exec(
            "yt-dlp", "--no-warnings", "--no-playlist", "-J", track.url,
            stdin=asyncio.subprocess.DEVNULL, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.DEVNULL)
        out, _ = await proc.communicate()
        return pick_streams(json.loads(out))
    except (OSError, ValueError):
        return None


class ResolveCache:
    """Streams resolved ahead of time, so the next track starts without the ~4 s yt-dlp wait."""
    TTL = 3600       # YouTube URLs live ~6 h; be conservative
    MAX = 8

    def __init__(self) -> None:
        self._d: dict[str, Resolution] = {}

    def get(self, track_id: str) -> Resolution | None:
        r = self._d.get(track_id)
        if r and time.time() - r.at < self.TTL:
            return r
        return None

    def put(self, track_id: str, res: Resolution) -> None:
        self._d.pop(track_id, None)
        self._d[track_id] = res
        while len(self._d) > self.MAX:
            self._d.pop(next(iter(self._d)))

    def clear(self) -> None:
        self._d.clear()

    def drop(self, track_id: str) -> None:
        self._d.pop(track_id, None)


def _track(e: dict) -> Track | None:
    if not e or not e.get("id"):
        return None
    title = clean((e.get("title") or "").strip())
    if not title or title in ("[Private video]", "[Deleted video]"):
        return None
    raw = e.get("channel") or e.get("uploader") or ""
    channel = clean(raw.removesuffix(" - Topic"))
    return Track(e["id"], title, channel, int(e.get("duration") or 0), raw.endswith(" - Topic"))


_channel_urls: dict[str, dict[str, str]] = {}      # flat channel name -> {"main": url, "topic": url}, from the latest searches
_recent_searches: dict[tuple[str, int], tuple[float, list]] = {}      # (query, n) -> (time, entries): the album lookup reuses the song search


def channel_urls(name: str) -> list[str]:
    """Channel urls known for an artist, the "- Topic" channel first (it has the albums), then the main channel."""
    d = _channel_urls.get("".join(re.findall(r"\w+", name.casefold())), {})
    return [u for u in (d.get("topic"), d.get("main")) if u]


def _entries(data: dict) -> list[tuple[Track, bool, int]]:
    """Search results with what ranking needs: (track, verified channel, views)."""
    out = []
    for e in data.get("entries") or []:
        t = _track(e)
        if t:
            if e.get("ie_key") != "YoutubeTab":         # a search can return the channel itself: not something to play
                out.append((t, bool(e.get("channel_is_verified")), int(e.get("view_count") or 0)))
            if e.get("channel_url") and t.channel:
                _channel_urls.setdefault("".join(re.findall(r"\w+", t.channel.casefold())), {})["topic" if t.topic else "main"] = str(e["channel_url"])
                if len(_channel_urls) > 500:
                    _channel_urls.pop(next(iter(_channel_urls)))
    return out


def _parse(data: dict) -> tuple[str, list[Track]]:
    entries = data.get("entries")
    if entries is None:  # a single video URL
        t = _track(data)
        return (data.get("title") or "Video"), ([t] if t else [])
    tracks = [t for t in map(_track, entries) if t]
    return (data.get("title") or "Playlist"), tracks


async def fetch_playlist(url: str) -> tuple[str, list[Track]]:
    if is_local_path(url):
        return await scan_folder(Path(url).expanduser())
    title, tracks = _parse(await _ytdlp_json(url))
    if not tracks:
        raise YtError("No playable videos found")
    return title, tracks


# Versions people rarely mean when they search for a song. Never removed, only moved down,
# and only when the query itself doesn't ask for them.
DEMOTE = ["karaoke", "slowed", "reverb", "nightcore", "8d", "sped up", "speed up", "tutorial", "reaction"]


def rank_results(tracks: list[Track], query: str) -> list[Track]:
    """Stable re-order: official '- Topic' audio and matching channels up, remixes/karaoke-style down."""
    q = query.lower()
    q_words = set(re.findall(r"\w+", q))

    def score(t: Track) -> int:
        title = t.title.lower()
        s = 0
        for w in DEMOTE:
            if w in title and w not in q:
                s -= 2
        if "cover" in title and "cover" not in q:
            s -= 1
        if t.topic:
            s += 1
        chan = set(re.findall(r"\w+", t.channel.lower()))
        if chan and chan <= q_words | set(re.findall(r"\w+", title)) and chan & q_words:
            s += 1
        return s

    return sorted(tracks, key=lambda t: -score(t))   # sorted() is stable


async def search_entries(query: str, n: int = 30) -> list[tuple[Track, bool, int]]:
    hit = _recent_searches.get((query, n))
    if hit and time.time() - hit[0] < 120:
        return hit[1]
    entries = await _search_entries(query, n)
    _recent_searches[(query, n)] = (time.time(), entries)
    if len(_recent_searches) > 8:
        _recent_searches.pop(next(iter(_recent_searches)))
    return entries


async def _search_entries(query: str, n: int) -> list[tuple[Track, bool, int]]:
    entries = _entries(await _ytdlp_json(f"ytsearch{n}:{query}"))
    if entries and sum(1 for t, _, _ in entries if t.channel) * 2 < len(entries):
        retry = _entries(await _ytdlp_json(f"ytsearch{n}:{query}"))      # YouTube sometimes answers without channel names
        if sum(1 for t, _, _ in retry if t.channel) > sum(1 for t, _, _ in entries if t.channel):
            entries = retry
    if not entries:
        raise YtError("No results")
    return entries


def ranked(entries, query: str, canonical=None, blocked=()) -> list[Track]:
    from .ranking import rank
    tracks = rank(entries, query, canonical, blocked)
    if not tracks:
        raise YtError("No results")
    return tracks


async def search(query: str, n: int = 30, canonical=None, blocked=()) -> list[Track]:
    """Best match first (see ranking.py). `canonical` = (artist, title) when known, `blocked` = channels the user hides."""
    return ranked(await search_entries(query, n), query, canonical, blocked)


async def search_playlists(query: str, n: int = 12) -> list[dict]:
    """YouTube playlists (albums, mixes) that match the query: [{id, title, channel, url}]. Empty on any trouble: this
    is an extra on top of the song results and must never break them."""
    import urllib.parse
    url = "https://www.youtube.com/results?search_query=" + urllib.parse.quote_plus(query) + "&sp=EgIQAw%3D%3D"   # filter: playlists
    try:
        data = await _ytdlp_json(url, n)
    except YtError:
        return []
    out = []
    for e in data.get("entries") or []:
        pid = str(e.get("id") or "")
        if not pid.startswith(("PL", "OLAK5uy", "RD", "UU")) or not e.get("title"):
            continue
        out.append({"id": pid, "title": clean(str(e["title"])), "channel": clean(str(e.get("channel") or e.get("uploader") or "")),
                    "url": f"https://www.youtube.com/playlist?list={pid}"})
    return out


async def channel_releases(url: str, n: int = 40) -> list[dict]:
    """The albums on an artist channel's Releases tab: [{id, title, channel, url}]. Empty on any trouble."""
    try:
        data = await _ytdlp_json(url.rstrip("/") + "/releases", n)
    except YtError:
        return []
    out = []
    for e in data.get("entries") or []:
        pid = str(e.get("id") or "")
        if pid.startswith("OLAK5uy") and e.get("title"):
            out.append({"id": pid, "title": clean(str(e["title"])), "channel": clean(str(data.get("channel") or data.get("uploader") or "")),
                        "url": f"https://www.youtube.com/playlist?list={pid}"})
    return out


async def radio(track_id: str, n: int = 50) -> list[Track]:
    """YouTube's auto "Mix" for a video (the seed comes first). --playlist-end keeps yt-dlp fast."""
    _, tracks = _parse(await _ytdlp_json(f"https://www.youtube.com/watch?v={track_id}&list=RD{track_id}",
                                         playlist_end=n))
    if not tracks:
        raise YtError("No radio found for this track")
    return tracks


def update_hint(path: str) -> str | None:
    """How to update a yt-dlp at `path` without being root: None if it can update itself (`yt-dlp -U`)."""
    if path.startswith(("/usr/", "/bin/", "/opt/")):
        return "sudo pacman -Syu yt-dlp"   # owned by the package manager: never run sudo ourselves
    return None


async def ytdlp_update() -> tuple[str, str]:
    """Check/update yt-dlp. Returns (version, message for the user)."""
    import shutil
    exe = shutil.which("yt-dlp")
    if not exe:
        raise YtError("yt-dlp is not installed")
    exe = os.path.realpath(exe)

    async def run(*args: str) -> str:
        proc = await asyncio.create_subprocess_exec(
            exe, *args, stdin=asyncio.subprocess.DEVNULL,
            stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.STDOUT)
        out, _ = await proc.communicate()
        return out.decode(errors="replace").strip()

    version = await run("--version")
    cmd = update_hint(exe)
    if cmd:
        return version, f"yt-dlp {version} is managed by pacman. To update, run in a terminal:  {cmd}"
    out = await run("-U")
    return await run("--version"), (out.splitlines() or ["updated"])[-1]


# --------------------------------------------------------------------------- local files

AUDIO_EXT = {".m4a", ".mp3", ".opus", ".ogg", ".oga", ".flac", ".wav", ".aac", ".wma", ".mka", ".webm"}
MUSIC_ROOT = Path(os.environ.get("XDG_MUSIC_DIR") or Path.home() / "Music") / "pyusic"
_ID_RE = re.compile(r"\[([A-Za-z0-9_-]{11})\]\.[A-Za-z0-9]+$")


def is_local_path(s: str) -> bool:
    return s.startswith(("/", "~", "./", "file://")) or Path(s).expanduser().is_dir()


def safe_name(name: str) -> str:
    name = re.sub(r'[\\/:*?"<>|\x00-\x1f]', "", clean(name)).strip(". ")
    return name[:100] or "playlist"


def offline_index() -> dict[str, Path]:
    """YouTube id -> downloaded file, for everything under the download folder."""
    found: dict[str, Path] = {}
    if MUSIC_ROOT.is_dir():
        for f in MUSIC_ROOT.rglob("*"):
            m = _ID_RE.search(f.name)
            if m and f.suffix.lower() in AUDIO_EXT:
                found[m.group(1)] = f
    return found


async def _probe(path: Path, sem: asyncio.Semaphore) -> Track:
    async with sem:
        title, artist, dur = path.stem, "", 0
        try:
            proc = await asyncio.create_subprocess_exec(
                "ffprobe", "-v", "quiet", "-print_format", "json", "-show_format", str(path),
                stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.DEVNULL,
            )
            out, _ = await proc.communicate()
            fmt = json.loads(out).get("format", {})
            tags = {k.lower(): v for k, v in fmt.get("tags", {}).items()}
            title = tags.get("title") or title
            artist = tags.get("artist") or tags.get("album_artist") or ""
            dur = int(float(fmt.get("duration") or 0))
        except Exception:
            pass
        m = _ID_RE.search(path.name)
        if not tags_ok(title, path) and m:
            title = re.sub(r"^\d+ - ", "", path.stem[: m.start()].strip())
        return Track(f"local:{path}", clean(title), clean(artist), dur)


def tags_ok(title: str, path: Path) -> bool:
    return title != path.stem


async def scan_folder(folder: Path) -> tuple[str, list[Track]]:
    if not folder.is_dir():
        raise YtError(f"Not a folder: {folder}")
    files = sorted(f for f in folder.rglob("*") if f.suffix.lower() in AUDIO_EXT)
    if not files:
        raise YtError("No audio files found in that folder")
    sem = asyncio.Semaphore(8)
    return folder.name, list(await asyncio.gather(*(_probe(f, sem) for f in files)))


def folder_changed(folder: str, since: float) -> bool:
    try:
        root = Path(folder).expanduser()
        return max(p.stat().st_mtime for p in [root, *root.glob("*")]) > since
    except (OSError, ValueError):
        return False


class Downloader:
    """Download tracks as tagged m4a files (cover + metadata embedded), a few at a time."""

    def __init__(self) -> None:
        self.procs: set[asyncio.subprocess.Process] = set()

    async def run(self, tracks: list[Track], dest: Path, progress, jobs: int = 3) -> tuple[int, int]:
        dest.mkdir(parents=True, exist_ok=True)
        have = set(offline_index_for(dest))
        sem = asyncio.Semaphore(jobs)
        state = {"done": 0, "failed": 0}
        todo = [t for t in tracks if not t.is_local_file]

        async def one(i: int, t: Track) -> None:
            async with sem:
                ok = t.id in have
                if not ok:
                    proc = await asyncio.create_subprocess_exec(
                        "yt-dlp", "--no-warnings", "--no-playlist", "-q",
                        "-f", "bestaudio[ext=m4a]/bestaudio", "-x", "--audio-format", "m4a",
                        "--embed-metadata", "--embed-thumbnail", "--convert-thumbnails", "jpg",
                        "-o", str(dest / f"{i + 1:03d} - %(title).120B [%(id)s].%(ext)s"), t.url,
                        stdin=asyncio.subprocess.DEVNULL, stdout=asyncio.subprocess.DEVNULL,
                        stderr=asyncio.subprocess.DEVNULL,
                    )
                    self.procs.add(proc)
                    try:
                        ok = (await proc.wait()) == 0
                    finally:
                        self.procs.discard(proc)
                state["done" if ok else "failed"] += 1
                progress(state["done"], state["failed"], len(todo))

        try:
            await asyncio.gather(*(one(i, t) for i, t in enumerate(todo)))
        finally:
            for p in list(self.procs):
                if p.returncode is None:
                    p.terminate()
        return state["done"], state["failed"]


def offline_index_for(folder: Path) -> dict[str, Path]:
    return {m.group(1): f for f in folder.glob("*") if (m := _ID_RE.search(f.name))}


def make_zip(folder: Path, zip_path: Path) -> None:
    import zipfile
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_STORED) as z:  # audio is already compressed
        for f in sorted(folder.iterdir()):
            if f.suffix.lower() in AUDIO_EXT:
                z.write(f, f"{folder.name}/{f.name}")


# --------------------------------------------------------------------------- storage


SCHEMA_VERSION = 1


class Store:
    """Saved playlists, settings, and cached track lists.

    library.json carries `schema_version`, a stable `device_id` and a `modified` timestamp, the groundwork
    for syncing between devices later. Keys this version does not know are kept on save (a newer app wrote them)."""

    def __init__(self, config_dir: Path | None = None, cache_dir: Path | None = None) -> None:
        """Directories are injected (Android has its own); default to the XDG ones."""
        self.config_dir = Path(config_dir) if config_dir else CONFIG_DIR
        self.cache_dir = Path(cache_dir) if cache_dir else CACHE_DIR
        self.config_dir.mkdir(parents=True, exist_ok=True)
        (self.cache_dir / "lists").mkdir(parents=True, exist_ok=True)
        (self.cache_dir / "thumbs").mkdir(parents=True, exist_ok=True)
        self.file = self.config_dir / "library.json"
        self._lock = threading.RLock()      # Android calls the core from several threads: one save at a time
        self.playlists: list[dict] = []
        self.favorites: list[Track] = []
        self.dead: dict[str, str] = {}     # track id -> why it failed for good (see player.is_permanent)
        self.device_id = uuid.uuid4().hex
        self.modified = 0.0
        self.extra: dict = {}              # unknown top-level keys, written back untouched
        self.settings: dict = {"volume": 70, "shuffle": False, "repeat": "off",
                               "viz_mode": "bars", "viz_color": "theme", "viz_gain": 1.0}
        try:
            data = json.loads(self.file.read_text())
        except OSError:
            data = None
        except ValueError:                  # unreadable: keep it aside instead of overwriting it with an empty library
            data = None
            try:
                self.file.replace(self.file.with_name(f"library.corrupt-{int(time.time())}.json"))
            except OSError:
                pass
        if isinstance(data, dict):
            self._load(data)

    def _load(self, data: dict) -> None:
        """Each part is read on its own: one odd field (e.g. one a newer app added) must not drop the rest."""
        def part(fn):
            try:
                fn()
            except (ValueError, TypeError, AttributeError, KeyError):
                pass
        known_track = Track.__dataclass_fields__
        part(lambda: setattr(self, "playlists", [p for p in data.get("playlists", []) if isinstance(p, dict)]))
        part(lambda: setattr(self, "favorites", [Track(**{k: v for k, v in t.items() if k in known_track})
                                                 for t in data.get("favorites", []) if isinstance(t, dict) and isinstance(t.get("id"), str)]))
        part(lambda: setattr(self, "dead", {str(k): str(v) for k, v in data["dead"].items()} if isinstance(data.get("dead"), dict) else {}))
        part(lambda: self.settings.update(data["settings"]) if isinstance(data.get("settings"), dict) else None)
        part(lambda: setattr(self, "device_id", data["device_id"]) if isinstance(data.get("device_id"), str) and data["device_id"] else None)
        part(lambda: setattr(self, "modified", float(data.get("modified", 0) or 0)))
        known = {"schema_version", "device_id", "modified", "playlists", "favorites", "dead", "settings"}
        self.extra = {k: v for k, v in data.items() if k not in known}

    def reset(self) -> None:
        """Forget everything the user made: playlists, favorites, dead marks, settings, cached lists and thumbnails, safety
        copies. The device id changes (it is a new, empty library). Used by "Delete all data"."""
        self.playlists, self.favorites, self.dead, self.extra = [], [], {}, {}
        self.settings = {"volume": 70, "shuffle": False, "repeat": "off", "viz_mode": "bars", "viz_color": "theme", "viz_gain": 1.0}
        self.device_id = uuid.uuid4().hex
        self.file.unlink(missing_ok=True)
        for p in self.config_dir.glob("library.before-import-*.json"):
            p.unlink(missing_ok=True)
        for name in ("discover.json", "discover.json.tmp"):
            (self.cache_dir / name).unlink(missing_ok=True)
        for sub in ("lists", "thumbs"):
            for f in (self.cache_dir / sub).glob("*"):
                if f.is_file():
                    f.unlink(missing_ok=True)

    def is_fav(self, track_id: str) -> bool:
        return any(t.id == track_id for t in self.favorites)

    def toggle_fav(self, track: Track) -> bool:
        """Add or remove; returns True when it is now a favorite."""
        with self._lock:
            return self._toggle_fav(track)

    def _toggle_fav(self, track: Track) -> bool:
        if self.is_fav(track.id):
            self.favorites = [t for t in self.favorites if t.id != track.id]
            added = False
        else:
            self.favorites.append(track)
            added = True
        self.save()
        return added

    DEAD_MAX = 500

    def mark_dead(self, track_id: str, reason: str) -> None:
        """Remember a track that failed for good, so it is skipped from now on."""
        with self._lock:
            self.dead.pop(track_id, None)          # re-insert last: the newest entry
            self.dead[track_id] = reason
            while len(self.dead) > self.DEAD_MAX:
                del self.dead[next(iter(self.dead))]
            self.save()

    def is_dead(self, track_id: str) -> bool:
        return track_id in self.dead

    def revive(self, track_id: str) -> None:
        """The track played fine after all: forget that it was dead."""
        if self.dead.pop(track_id, None) is not None:
            self.save()

    def save(self) -> None:
        with self._lock:
            tmp = self.file.with_suffix(f".{uuid.uuid4().hex[:8]}.tmp")
            self.modified = time.time()
            tmp.write_text(json.dumps({**self.extra, "schema_version": SCHEMA_VERSION, "device_id": self.device_id,
                                       "modified": self.modified, "playlists": self.playlists,
                                       "settings": self.settings, "favorites": [asdict(t) for t in self.favorites],
                                       "dead": self.dead}, indent=2))
            tmp.replace(self.file)

    def add(self, name: str, url: str) -> int:
        for i, p in enumerate(self.playlists):
            if p.get("url") == url:
                p["name"] = name
                self.save()
                return i
        self.playlists.append({"name": name, "url": url})
        self.save()
        return len(self.playlists) - 1

    def remove(self, index: int) -> None:
        p = self.playlists.pop(index)
        if p.get("url"):  # local playlists have no cache file
            self._list_file(p["url"]).unlink(missing_ok=True)
        self.save()

    def _list_file(self, url: str) -> Path:
        return self.cache_dir / "lists" / (hashlib.sha1(url.encode()).hexdigest() + ".json")

    def load_cached(self, url: str) -> tuple[list[Track], float] | None:
        f = self._list_file(url)
        try:
            tracks = [Track(**t) for t in json.loads(f.read_text())]
            for t in tracks:
                t.title, t.channel = clean(t.title), clean(t.channel)
            return tracks, f.stat().st_mtime
        except (OSError, ValueError, TypeError):
            return None

    def save_cached(self, url: str, tracks: list[Track]) -> None:
        self._list_file(url).write_text(json.dumps([asdict(t) for t in tracks]))

    @staticmethod
    def is_stale(mtime: float, hours: float = 6) -> bool:
        return time.time() - mtime > hours * 3600

    def needs_refresh(self, url: str, mtime: float) -> bool:
        if is_local_path(url):
            return folder_changed(url, mtime)
        return self.is_stale(mtime)


# --------------------------------------------------------------------------- thumbnails


def thumb_bytes(video_id: str, quality: str, cache_dir: Path | None = None) -> bytes | None:
    """Raw JPEG of a YouTube thumbnail (cached on disk), or None. No image library needed."""
    path = (Path(cache_dir) if cache_dir else CACHE_DIR) / "thumbs" / f"{video_id}.{quality}.jpg"
    if path.exists():
        return path.read_bytes()
    try:
        req = urllib.request.Request(
            f"https://i.ytimg.com/vi/{video_id}/{quality}.jpg", headers={"User-Agent": "Mozilla/5.0"}
        )
        with urllib.request.urlopen(req, timeout=10) as r:
            data = r.read()
    except Exception:
        return None
    if len(data) < 2000:  # YouTube serves a tiny grey placeholder when a size doesn't exist
        return None
    path.write_bytes(data)
    return data
