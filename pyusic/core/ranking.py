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
import unicodedata
from collections import Counter

from .youtube import Track

SUFFIXES = (" - Topic", "VEVO", "Vevo", " OFFICIAL", " Official")
# Versions people rarely mean (moved down unless the query asks for them): word -> penalty
PENALTY = {"karaoke": 3, "slowed": 3, "reverb": 3, "nightcore": 3, "8d": 3, "sped up": 3, "speed up": 3, "tutorial": 3,
           "reaction": 3, "mashup": 3, "cover": 2, "remix": 2, "instrumental": 2, "bass boosted": 3, "live": 3, "tour": 2, "concert": 2, "acoustic": 2, "unplugged": 2, "session": 2,
           "full album": 3, "compilation": 3, "best of": 3, "playlist": 3, "1 hour": 3, "mix": 1,
           "interview": 3, "intervista": 3, "trailer": 3, "documentary": 3, "documentario": 3, "news": 2, "behind the scenes": 2,
           "making of": 2, "unboxing": 3, "gameplay": 3, "radio edit": 1, "review": 3, "how to": 3, "lesson": 3,
           "lezione": 3, "recensione": 3}
LONG_S = 20 * 60
_NOISE = {"official", "video", "audio", "music", "hd", "hq", "4k", "remastered", "remaster", "explicit", "lyric", "lyrics", "clean",
          "version", "upgrade", "uhd", "visualizer", "mv", "m", "v"}
_BRACKET = re.compile(r"[\(\[][^\)\]]*[\)\]]")
_GENERIC = re.compile(r"\s*(?:official|music|vevo|records|tv|channel)$", re.I)
_DASH = re.compile(r"\s[-\u2013\u2014]\s")


def _dupe_title(title: str, channel: str = "") -> str:
    """A title reduced to what makes two uploads the same song: no '(Official Video)'-style noise, no channel name around it."""
    def keep(m):
        words = set(_tokens(m.group(0)))
        return " " if words <= _NOISE else m.group(0)
    t = _BRACKET.sub(keep, title)
    chan = _flat(chan_name(channel))
    parts = [p for p in _DASH.split(t) if _flat(p) and _flat(p) != chan]
    return _flat(" ".join(parts)) or _flat(title)


def chan_name(channel: str) -> str:
    """Channel name without the ' - Topic' / VEVO / Official suffix."""
    a = (channel or "").strip()
    for suf in SUFFIXES:
        if a.endswith(suf) and len(a) > len(suf):
            a = a[: -len(suf)].strip()
    m = _GENERIC.search(a)                 # "EminemMusic", "Adele Official", "Queen Records": the artist's name, then a label word
    if m and len(a[: m.start()].strip()) >= 3:
        a = a[: m.start()].strip()
    return a


def _tokens(s: str) -> list[str]:
    """Lower-case words without accents ("André" == "Andrè" == "andre")."""
    plain = "".join(c for c in unicodedata.normalize("NFKD", (s or "").casefold()) if not unicodedata.combining(c))
    return re.findall(r"\w+", plain)


def _flat(s: str) -> str:
    return "".join(_tokens(s))                      # "LinkinPark" == "Linkin Park"


def _has(text: str, word: str) -> bool:
    return re.search(rf"(?<!\w){re.escape(word)}(?!\w)", text) is not None


def infer_artist(entries, query: str) -> str:
    """The artist the query names, judged from the results: a verified/Topic channel (or one that shows up twice) whose
    whole name is in the query. A channel named like the query itself ("Back in Black - Topic") is a song, not the artist."""
    q = set(_tokens(query))
    seen: Counter[str] = Counter()
    chans: Counter[str] = Counter(chan_name(t.channel) for t, _, _ in entries)
    for t, verified, _ in entries:
        name = chan_name(t.channel)
        toks = set(_tokens(name))
        if toks and toks <= q and toks != q and (verified or t.topic or chans[name] >= 2):
            seen[name] += 1
    return seen.most_common(1)[0][0] if seen else ""


def infer_artist_weak(entries, query: str) -> str:
    """The query has no artist: the verified/Topic channel that most results of the song come from (at least twice)."""
    q = set(_tokens(query))
    if not q:
        return ""
    cnt: Counter[str] = Counter()
    views: Counter[str] = Counter()
    for t, verified, v in entries:
        name = chan_name(t.channel)
        toks = set(_tokens(name))
        if not toks or toks == q or not (verified or t.topic):
            continue
        if len(q & set(_tokens(t.title))) / len(q) < 0.6:
            continue
        cnt[name] += 1
        views[name] += v
    best = [(c, views[n], n) for n, c in cnt.items() if c >= 2]
    return max(best)[2] if best else ""


def rank(entries, query: str, canonical: tuple[str, str] | None = None, blocked=()) -> list[Track]:
    """Tracks ordered best first. `canonical` = (artist, title) of the song the query means, if known."""
    blocked_n = {_flat(b) for b in blocked}
    entries = [e for e in entries if _flat(chan_name(e[0].channel)) not in blocked_n and _flat(e[0].channel) not in blocked_n]
    q = query.casefold()
    artist = canonical[0] if canonical and canonical[0] else infer_artist(entries, query)
    weak = False
    if not artist:
        artist, weak = infer_artist_weak(entries, query), True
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
            s += 2.5 if weak else 4
            if t.topic:
                s += 1
        elif art_f:
            s -= 1 + (1 if art_f in _flat(title) else 0)       # another channel: a cover, or someone else's upload of the artist's song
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
        if not official and re.search(r"lyric|testo|letra|paroles", title) and not re.search(r"lyric|testo|letra|paroles", q):
            s -= 1.5                                   # someone else's lyric video
        if t.duration <= 0:
            s -= 5                                     # a live stream or an unplayable stub
        elif t.duration < 45:
            s -= 3                                     # a clip or a teaser, not the song
        elif t.duration > LONG_S and not re.search(r"album|full|hour|mix|playlist|compilation|best of", q):
            s -= 3
        if art_f and _flat(title) in (art_f, _flat(name)) and _flat(query) != _flat(title):
            s -= 5                                     # the title is only the artist's name: the artist, not a song
        if views > 0:
            s += min(1.0, math.log10(views) / 10)
        return s

    out: list[Track] = []
    seen: dict[tuple, list[int]] = {}
    for e in sorted(entries, key=lambda e: -score(e)):                 # sorted() is stable
        t = e[0]
        key = (_flat(t.channel), t.topic, _dupe_title(t.title, t.channel))      # the same song uploaded twice by a channel
        if any(abs(d - t.duration) <= 15 for d in seen.get(key, [])):
            continue
        seen.setdefault(key, []).append(t.duration)
        out.append(t)
    return out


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
        official = str(it.get("id", "")).startswith("OLAK5uy") or (bool(n_toks) and n_toks <= q and n_toks != q)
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
    out, seen = [], set()
    for _, it in scored:                                # "Kendrick Lamar Videos" from two channels: once
        k = _flat(it.get("title", ""))
        if k not in seen:
            seen.add(k)
            out.append(it)
    return out[:n]


def official_albums(releases: list[dict], query: str, artist: str, n: int = 3) -> list[dict]:
    """The artist's own albums that the query names (by title words besides the artist). When the query is only the
    artist, their first albums. Every item is marked official."""
    rest = set(_tokens(query)) - set(_tokens(artist))
    rest -= {"album", "full", "official", "audio", "song", "music"}
    out = []
    for r in releases:
        if not rest:
            out.append({**r, "official": True})
            continue
        toks = set(_tokens(r.get("title", "")))
        ql = query.casefold()
        if any(_has(r.get("title", "").casefold(), w) and not _has(ql, w) for w in ("remix", "live", "instrumental", "karaoke", "covers", "cover", "demo")):
            continue
        cover = len(rest & toks) / len(rest)
        if cover >= 0.6 and len(toks) <= len(rest) + 4:      # the album is "Master of Puppets", not a long box-set title
            out.append({**r, "official": True, "_c": cover})
    out.sort(key=lambda r: (-r.get("_c", 0), len(r.get("title", ""))))
    final, seen = [], set()
    for r in out:                                      # "Laundry Service" and its "(Expanded Edition)": the plain one only
        base = _flat(_BRACKET.sub(" ", r.get("title", ""))) or _flat(r.get("title", ""))
        if base not in seen:
            seen.add(base)
            final.append({k: v for k, v in r.items() if k != "_c"})
    return final[:n]
