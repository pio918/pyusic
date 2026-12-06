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
DURATION_SLACK = 15       # seconds: a match this close to Spotify's length counts as the same recording


@dataclass(frozen=True)
class SpotifyTrack:
    title: str
    artists: str
    seconds: int = 0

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
    m = _URL.search(text or "") or _URI.search(text or "")
    return (m.group(1).lower(), m.group(2)) if m else None


def is_spotify_link(text: str) -> bool:
    return parse_url(text) is not None


def _find_list(o):
    if isinstance(o, dict):
        if isinstance(o.get("trackList"), list):
            return o
        for v in o.values():
            r = _find_list(v)
            if r:
                return r
    elif isinstance(o, list):
        for v in o:
            r = _find_list(v)
            if r:
                return r
    return None


def parse_embed(html: str, kind: str, ident: str) -> SpotifyList:
    """The list inside an embed page. ValueError when the page has no track list (private, removed, or Spotify
    changed the page)."""
    m = _NEXT.search(html or "")
    if not m:
        raise ValueError("no data in the Spotify page")
    try:
        entity = _find_list(json.loads(m.group(1)))
    except ValueError:
        entity = None
    if not entity:
        raise ValueError("no track list in the Spotify page")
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


def pick(wanted: SpotifyTrack, results: list[Track]) -> tuple[Track | None, bool]:
    """Best YouTube result for a Spotify track -> (track, sure). Results arrive best first (ranking.py). In order:
    the artist's own channel with a length close to Spotify's (a video may carry an intro: ARTIST_SLACK), then any
    upload within DURATION_SLACK, then the first result flagged as unsure. No results -> (None, False)."""
    if not results:
        return None, False
    if not wanted.seconds:
        return results[0], True

    def near(t: Track, slack: int) -> bool:
        return bool(t.duration) and abs(t.duration - wanted.seconds) <= slack

    for t in results:
        if _artist_channel(wanted, t) and near(t, ARTIST_SLACK):
            return t, True
    for t in results:
        if near(t, DURATION_SLACK):
            return t, True
    return results[0], False
