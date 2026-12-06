"""Search result ranking: the song people mean comes first, from the artist's own channel; reposts, lyric videos,
live takes and compilations go down. Pure core (no network, no UI): everything here works on what yt-dlp returns.

An "entry" is (Track, verified, views): `verified` = YouTube's verified-channel badge, `views` = view count (0 if unknown).
The artist is `canonical` (looked up online, see canon.py) or inferred from the results: a verified or "- Topic" channel
whose name is in the query ("crawling linkin park" -> Linkin Park). Nothing is ever removed except the channels the user
blocked; unwanted results are only moved down.
"""
from __future__ import annotations

import math
import re
from collections import Counter

from .youtube import Track

SUFFIXES = (" - Topic", "VEVO", "Vevo", " OFFICIAL", " Official")
# Versions people rarely mean (moved down unless the query asks for them): word -> penalty
PENALTY = {"karaoke": 3, "slowed": 3, "reverb": 3, "nightcore": 3, "8d": 3, "sped up": 3, "speed up": 3, "tutorial": 3,
           "reaction": 3, "mashup": 3, "cover": 2, "remix": 2, "instrumental": 2, "bass boosted": 3, "live": 1,
           "full album": 3, "compilation": 3, "best of": 3, "playlist": 3, "1 hour": 3, "mix": 1}
LONG_S = 20 * 60


def chan_name(channel: str) -> str:
    """Channel name without the ' - Topic' / VEVO / Official suffix."""
    a = (channel or "").strip()
    for suf in SUFFIXES:
        if a.endswith(suf) and len(a) > len(suf):
            a = a[: -len(suf)].strip()
    return a


def _tokens(s: str) -> list[str]:
    return re.findall(r"\w+", (s or "").casefold())


def _flat(s: str) -> str:
    return "".join(_tokens(s))                      # "LinkinPark" == "Linkin Park"


def _has(text: str, word: str) -> bool:
    return re.search(rf"(?<!\w){re.escape(word)}(?!\w)", text) is not None


def infer_artist(entries, query: str) -> str:
    """The artist the query names, judged from the results: a verified/Topic channel whose whole name is in the query."""
    q = set(_tokens(query))
    seen: Counter[str] = Counter()
    for t, verified, _ in entries:
        name = chan_name(t.channel)
        toks = _tokens(name)
        if (verified or t.topic) and toks and set(toks) <= q:
            seen[name] += 1
    return seen.most_common(1)[0][0] if seen else ""


def rank(entries, query: str, canonical: tuple[str, str] | None = None, blocked=()) -> list[Track]:
    """Tracks ordered best first. `canonical` = (artist, title) of the song the query means, if known."""
    blocked_n = {_flat(b) for b in blocked}
    entries = [e for e in entries if _flat(chan_name(e[0].channel)) not in blocked_n and _flat(e[0].channel) not in blocked_n]
    q = query.casefold()
    artist = canonical[0] if canonical and canonical[0] else infer_artist(entries, query)
    art_f = _flat(artist)
    song_t = set(_tokens(canonical[1])) if canonical and canonical[1] else set()
    rest = set(_tokens(query)) - set(_tokens(artist))        # what the query says besides the artist: the song
    rest -= {"official", "video", "audio", "song", "music"}

    def score(e) -> float:
        t, verified, views = e
        title = t.title.casefold()
        name = chan_name(t.channel)
        official = bool(art_f) and _flat(name) == art_f
        s = 0.0
        if official:
            s += 4
            if t.topic:
                s += 1
        elif art_f and art_f in _flat(title):
            s -= 1                                     # someone else's upload of the artist's song
        if verified and not official:
            s += 0.5
        have = set(_tokens(title))
        if rest:
            ratio = len(rest & have) / len(rest)             # the song asked for, not another song by the same artist
            s += 4 * ratio - 2
        if song_t and song_t <= have:
            s += 1
        pen = 0
        for w, p in PENALTY.items():
            if _has(title, w) and not _has(q, w):
                pen += p
        s -= min(pen, 4)
        if t.duration <= 0:
            s -= 5                                     # a live stream or an unplayable stub
        elif t.duration > LONG_S and not re.search(r"album|full|hour|mix|playlist|compilation|best of", q):
            s -= 3
        if art_f and _flat(title) in (art_f, _flat(name)) and _flat(query) != _flat(title):
            s -= 5                                     # the title is only the artist's name: the artist, not a song
        if views > 0:
            s += min(1.0, math.log10(views) / 10)
        return s

    return [e[0] for e in sorted(entries, key=lambda e: -score(e))]    # sorted() is stable


def is_blocked(t: Track, blocked) -> bool:
    """True when the track's channel is on the user's block list (compared ignoring case, spaces and the Topic/VEVO suffix)."""
    f = {_flat(b) for b in blocked or []}
    return bool(f) and (_flat(t.channel) in f or _flat(chan_name(t.channel)) in f)


def looks_like_repost(t: Track) -> bool:
    """A re-upload of someone else's song ('Artist - Song (Lyrics)' from a channel that is not the artist): not worth suggesting."""
    from .stats import artist_of
    return not t.topic and _flat(artist_of(t.channel, t.topic, t.title)) != _flat(chan_name(t.channel)) and bool(t.channel)


def rank_playlists(items: list[dict], query: str, n: int = 5) -> list[dict]:
    """Albums and playlists that match the query, best first. Each item: {title, channel, url, id}. Playlists that cover less
    than 60% of the words typed are left out (they are noise, not the album asked for). `official` marks the artist's
    own albums: YouTube's auto-generated album playlists (OLAK5uy_...), or a channel that is the artist."""
    q = set(_tokens(query))
    if not q:
        return []
    scored = []
    for it in items:
        title = str(it.get("title", ""))
        toks = set(_tokens(title))
        cover = len(q & toks) / len(q)
        name = chan_name(str(it.get("channel", "")))
        n_toks = set(_tokens(name))
        official = str(it.get("id", "")).startswith("OLAK5uy") or str(it.get("channel", "")).endswith((" - Topic", "VEVO", "Vevo")) \
            or (bool(n_toks) and n_toks <= q)
        cover_with_chan = len(q & (toks | n_toks)) / len(q)          # the artist may be the channel, not in the title
        if cover_with_chan < 0.6:
            continue
        s = 4 * cover_with_chan + (3 if official else 0)
        if _has(title.casefold(), "album"):
            s += 1
        pen = sum(p for w, p in PENALTY.items() if w != "full album" and _has(title.casefold(), w) and not _has(query.casefold(), w))
        s -= min(pen, 4)
        scored.append((s, {**it, "official": official}))
    scored.sort(key=lambda x: -x[0])
    return [x[1] for x in scored[:n]]
