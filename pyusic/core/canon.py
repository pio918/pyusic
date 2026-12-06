"""Which song does a search mean? (opt-in, `search_online`): one iTunes Search request with the text the user typed.

Returns (artist, title) of the best match, or None. A match counts only if the artist and title together cover most of
the words typed, so a wrong guess never reorders the results. Nothing else is sent. `fetch(url) -> dict` is injectable.
Pure core: stdlib only.
"""
from __future__ import annotations

import re
import urllib.parse

from .genres import Transient, _fetch

_cache: dict[str, tuple[str, str] | None] = {}


def _toks(s: str) -> set[str]:
    return set(re.findall(r"\w+", s.casefold()))


def lookup(query: str, fetch=None) -> tuple[str, str] | None:
    q = " ".join(query.split())[:100]
    if len(q) < 3:
        return None
    if q.casefold() in _cache:
        return _cache[q.casefold()]
    fetch = fetch or _fetch
    try:
        d = fetch("https://itunes.apple.com/search?" + urllib.parse.urlencode({"term": q, "entity": "song", "limit": 5}))
    except Transient:
        return None                                     # not cached: try again next time
    want = _toks(q)
    best = None
    for r in d.get("results", []):
        artist, title = str(r.get("artistName", "")), str(r.get("trackName", ""))
        have = _toks(artist) | _toks(re.sub(r"[\(\[].*", "", title))
        if want and len(want & have) / len(want) >= 0.7 and _toks(artist) & want:
            best = (artist, re.sub(r"\s*[\(\[].*", "", title).strip())
            break
    _cache[q.casefold()] = best
    if len(_cache) > 200:
        _cache.pop(next(iter(_cache)))
    return best
