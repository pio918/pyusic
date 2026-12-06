"""Spotify playlists and albums, read without an account: the public embed page lists every track (title, artists,
length). Only the playlist id is sent to Spotify. The tracks are then matched to YouTube by the caller (api.py).

Pure functions here (url parsing, page parsing, picking the match); the one network call is `fetch`."""
from __future__ import annotations

import json
import re
import unicodedata
import urllib.request
from dataclasses import dataclass

from .youtube import Track

_ID = r"([A-Za-z0-9]{10,32})"
_URL = re.compile(r"open\.spotify\.com/(?:intl-[a-z]{2,3}(?:-[a-z]{2,4})?/)?(playlist|album)/" + _ID, re.I)
_URI = re.compile(r"spotify:(playlist|album):" + _ID, re.I)
_NEXT = re.compile(r'<script id="__NEXT_DATA__"[^>]*>(.*?)</script>', re.S)
_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64; rv:130.0) Gecko/20100101 Firefox/130.0"
MAX_BYTES = 3_000_000
EMBED_LIMIT = 100          # the embed page lists at most this many tracks, however long the playlist
ARTIST_SLACK = 45         # seconds: wider for the artist's own channel (official videos add intros and outros)
ARTIST_LONGER = 180       # seconds: an official video can be much longer than the song (intro, story); still beats a third-party upload
DURATION_SLACK = 15       # seconds: a match this close to Spotify's length counts as the same recording


@dataclass(frozen=True)
class SpotifyTrack:
    title: str
    artists: str
    seconds: int = 0

    def queries(self) -> list[str]:
        """Searches to try in turn: the plain one first, then ones that favour the title (YouTube's search is fussy with short
        or common titles)."""
        first = self.artists.split(",")[0].strip()
        base = self.query
        return [base, f'"{self.title}" {first}'.strip(), f"{first} - {self.title} official audio".strip()]

    @property
    def query(self) -> str:
        """Search text: the first artist and the title (extra artists and "feat." tails only add noise)."""
        first = self.artists.split(",")[0].strip()
        return f"{first} {self.title}".strip()


@dataclass(frozen=True)
class SpotifyList:
    kind: str                 # "playlist" | "album"
    id: str
    name: str
    tracks: list[SpotifyTrack]


def parse_url(text: str) -> tuple[str, str] | None:
    """('playlist'|'album', id) from an open.spotify.com link or a spotify: URI; None for anything else."""
    # several links in one text (a new one pasted after an old one): the last is the one the user just added
    found = list(_URL.finditer(text or "")) + list(_URI.finditer(text or ""))
    if not found:
        return None
    m = max(found, key=lambda x: x.start())
    return m.group(1).lower(), m.group(2)


def is_spotify_link(text: str) -> bool:
    return parse_url(text) is not None


def _find_lists(o, out: list) -> list:
    """Every dict of the page that carries a trackList (normally one: the list being embedded)."""
    if isinstance(o, dict):
        if isinstance(o.get("trackList"), list):
            out.append(o)
        for v in o.values():
            _find_lists(v, out)
    elif isinstance(o, list):
        for v in o:
            _find_lists(v, out)
    return out


def parse_embed(html: str, kind: str, ident: str) -> SpotifyList:
    """The list inside an embed page. ValueError when the page has no track list (private, removed, or Spotify
    changed the page)."""
    m = _NEXT.search(html or "")
    if not m:
        raise ValueError("no data in the Spotify page")
    try:
        lists = _find_lists(json.loads(m.group(1)), [])
    except ValueError:
        lists = []
    # only the list whose id is the one asked for: a private or unavailable list must fail, never fall back to another
    entity = next((e for e in lists if ident in (str(e.get("id") or ""), str(e.get("uri") or "").rsplit(":", 1)[-1])), None)
    if not entity:
        raise ValueError("no track list for this link in the Spotify page")
    tracks = []
    for t in entity["trackList"]:
        title = str(t.get("title") or "").strip()
        if not title:
            continue
        tracks.append(SpotifyTrack(title, str(t.get("subtitle") or "").strip(), int((t.get("duration") or 0) // 1000)))
    return SpotifyList(kind, ident, str(entity.get("title") or entity.get("name") or "Spotify").strip(), tracks)


def fetch(kind: str, ident: str, timeout: float = 20) -> SpotifyList:
    req = urllib.request.Request(f"https://open.spotify.com/embed/{kind}/{ident}", headers={"User-Agent": _USER_AGENT})
    with urllib.request.urlopen(req, timeout=timeout) as r:        # noqa: S310 - fixed https host
        html = r.read(MAX_BYTES).decode("utf-8", "replace")
    return parse_embed(html, kind, ident)


def _flat(text: str) -> str:
    return re.sub(r"[^a-z0-9]", "", unicodedata.normalize("NFKD", text.lower()).encode("ascii", "ignore").decode())


def _artist_channel(wanted: SpotifyTrack, t: Track) -> bool:
    """The upload comes from the artist's own channel (or the auto-generated Topic one)."""
    first = _flat(wanted.artists.split(",")[0])
    return bool(t.topic or (first and first in _flat(t.channel)))


_NOISE = re.compile(r"\(.*?\)|\[.*?\]|\b(feat|ft|featuring|with|remaster(ed)?|remix|version|mono|stereo|\d{4})\b", re.I)


def _words(text: str) -> set[str]:
    base = unicodedata.normalize("NFKD", _NOISE.sub(" ", text).lower()).encode("ascii", "ignore").decode()
    return {w for w in re.findall(r"[a-z0-9]+", base) if len(w) > 1 or w.isdigit()}


_VERSION = re.compile(r"\b(acoustic|live|stripped|slowed|sped|speed|reverb|remix|instrumental|karaoke|cover|8d|nightcore|loop|demo|unplugged)\b", re.I)


def _other_version(wanted: SpotifyTrack, t: Track) -> bool:
    """The upload is a different version (acoustic, live, slowed...) of a song Spotify lists in its plain form."""
    mine = {m.lower() for m in _VERSION.findall(wanted.title)}
    return any(m.lower() not in mine for m in _VERSION.findall(t.title))


def _relevant(wanted: SpotifyTrack, t: Track, versions: bool = True) -> bool:
    """The upload is that song: most words of the Spotify title appear in the YouTube title (or channel)."""
    want = _words(wanted.title)
    if not want:
        return True
    have = _words(t.title) | _words(t.channel)
    return len(want & have) / len(want) >= 0.6 and not (versions and _other_version(wanted, t))


def pick(wanted: SpotifyTrack, results: list[Track]) -> tuple[Track | None, bool]:
    """Best YouTube result for a Spotify track -> (track, sure). Only uploads whose title is that song count (a random
    video of the same length is not a match). Results arrive best first (ranking.py). In order: the artist's own
    channel with a length close to Spotify's (a video may carry an intro: ARTIST_SLACK), then the artist's own much longer
    video (unsure), then any upload within
    DURATION_SLACK, then the first relevant one flagged as unsure. Only another version (live, acoustic) -> that one, unsure.
    Nothing relevant -> (None, False): reported as not found."""
    exact = [t for t in results if _relevant(wanted, t)]
    if not exact:
        # only another version (live, acoustic...) of the song exists: offered, but flagged for the user to check
        other = [t for t in results if _relevant(wanted, t, versions=False)]
        return (other[0], False) if other else (None, False)
    results = exact
    if not wanted.seconds:
        return results[0], True

    def near(t: Track, slack: int) -> bool:
        return bool(t.duration) and abs(t.duration - wanted.seconds) <= slack

    for t in results:
        if _artist_channel(wanted, t) and near(t, ARTIST_SLACK):
            return t, True
    for t in results:       # the artist's own (longer) video: the official version, but worth a look
        if _artist_channel(wanted, t) and t.duration and 0 < t.duration - wanted.seconds <= ARTIST_LONGER:
            return t, False
    for t in results:
        if near(t, DURATION_SLACK):
            return t, True
    return results[0], False
