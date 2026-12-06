"""Genres per artist (core/genres.py): fake network, no real requests."""
import json

import pytest

import pyusic.core.api as api
import pyusic.core.genres as gn
from pyusic.core.stats import Stats


def itunes(*pairs):
    return {"results": [{"artistName": n, "primaryGenreName": g} for n, g in pairs]}


def mb(*artists):
    return {"artists": [{"name": n, "score": s, "tags": [{"name": t, "count": c} for t, c in tags]} for n, s, tags in artists]}


def make_fetch(it=None, m=None, calls=None):
    def fetch(url):
        if calls is not None:
            calls.append(url)
        if "itunes" in url:
            if isinstance(it, Exception):
                raise it
            return it or {"results": []}
        if isinstance(m, Exception):
            raise m
        return m or {"artists": []}
    return fetch


nosleep = lambda s: None


def test_itunes_exact_name_wins_and_skips_other_artists():
    f = make_fetch(it=itunes(("Oasis Tribute", "Pop"), ("OASIS", "Rock"), ("Oasis", "Hip-Hop/Rap")))
    assert gn.lookup("Oasis", f, nosleep) == ("Rock", "itunes")


def test_itunes_without_exact_match_falls_back_to_musicbrainz_with_pretty_tag():
    calls = []
    f = make_fetch(it=itunes(("Somebody Else", "Pop")), m=mb(("Tobu", 100, [("progressive house", 3), ("dance", 9)])), calls=calls)
    assert gn.lookup("Tobu", f, nosleep) == ("Dance", "musicbrainz") and len(calls) == 2


def test_musicbrainz_low_score_or_no_tags_means_not_found():
    assert gn.lookup("X", make_fetch(m=mb(("X", 60, [("rock", 5)]))), nosleep) == (None, "none")
    assert gn.lookup("X", make_fetch(m=mb(("X", 100, []))), nosleep) == (None, "none")


def test_network_errors_are_transient():
    with pytest.raises(gn.Transient):
        gn.lookup("X", make_fetch(it=gn.Transient("down")), nosleep)
    with pytest.raises(gn.Transient):
        gn.lookup("X", make_fetch(m=gn.Transient("503")), nosleep)


def test_cache_resolves_persists_and_does_not_ask_twice(tmp_path):
    calls = []
    c = gn.GenreCache(tmp_path)
    f = make_fetch(it=itunes(("A", "Rock")), calls=calls)
    r = c.resolve(["A", "B"], limit=1, fetch=f, sleep=nosleep)
    assert r == {"resolved": 1, "not_found": 0, "pending": 1, "stopped": False}
    assert gn.GenreCache(tmp_path).get("a") == "Rock"                 # persisted, key is case-insensitive
    n = len(calls)
    c.resolve(["A"], fetch=f, sleep=nosleep)
    assert len(calls) == n                                            # cached: no new request


def test_not_found_is_cached_then_retried_after_30_days(tmp_path):
    t = [1000.0]
    c = gn.GenreCache(tmp_path, clock=lambda: t[0])
    f = make_fetch()
    assert c.resolve(["Z"], fetch=f, sleep=nosleep)["not_found"] == 1
    assert c.pending(["Z"]) == []
    t[0] += 31 * 86400
    assert c.pending(["Z"]) == ["Z"]


def test_transient_error_stops_the_run_and_caches_nothing(tmp_path):
    c = gn.GenreCache(tmp_path)
    r = c.resolve(["A", "B"], fetch=make_fetch(it=gn.Transient("offline")), sleep=nosleep)
    assert r["stopped"] and r["resolved"] == 0 and r["pending"] == 2 and c.data == {}


def test_placeholder_artist_is_never_looked_up(tmp_path):
    assert gn.GenreCache(tmp_path).pending(["?", "", "Real"]) == ["Real"]


def test_summary_genres_by_minutes_with_unknown_last(tmp_path):
    st = Stats(tmp_path / "s")
    for i, (a, ms) in enumerate([("Oasis", 90_000), ("Kings", 120_000), ("Nobody", 500_000), ("Oasis", 60_000)]):
        st.record({"id": f"v{i}", "title": "t", "channel": a, "duration": 200}, ms, f"p{i}")
    g = {"Oasis": "Rock", "Kings": "Rock"}.get
    rows = st.summary("all", genre_of=g)["genres"]
    assert rows[0] == {"name": "Rock", "ms": 270_000, "plays": 3} and rows[-1]["name"] is None and rows[-1]["ms"] == 500_000
    assert st.summary("all")["genres"] is None
    assert st.artists()[0] == "Nobody"


def test_facade_opt_in_flow(tmp_path, monkeypatch):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "files" / "config"), str(tmp_path / "cache"))
    api._stats.record({"id": "a", "title": "t", "channel": "Oasis - Topic", "duration": 200}, 60_000, "p")
    calls = []
    monkeypatch.setattr(gn, "_fetch", make_fetch(it=itunes(("Oasis", "Rock")), calls=calls))
    monkeypatch.setattr(gn.time, "sleep", nosleep)
    off = json.loads(api.stats_summary("all"))
    assert off["genres"] is None and off["genres_online"] is False
    assert json.loads(api.genres_resolve())["enabled"] is False and calls == []          # off by default: no network at all
    api.set_setting("genres_online", "true")
    assert json.loads(api.stats_summary("all"))["genres"] == [{"name": None, "ms": 60_000, "plays": 1}]
    r = json.loads(api.genres_resolve())
    assert r["enabled"] and r["resolved"] == 1 and r["pending"] == 0 and len(calls) == 1
    assert json.loads(api.stats_summary("all"))["genres"] == [{"name": "Rock", "ms": 60_000, "plays": 1}]
    api.stats_clear()
    assert not (tmp_path / "files" / "config" / "stats" / "genres.json").exists()


def test_manual_genre_wins_and_survives_clear(tmp_path):
    c = gn.GenreCache(tmp_path, clock=lambda: 1000.0)
    c.data[gn.key("Band")] = {"genre": "Pop", "source": "itunes", "ts": 0}
    assert c.set_manual("Band", "  Math   Rock ") == "Math Rock"
    assert c.get("Band") == "Math Rock" and c.known("Band")
    calls = []
    c.resolve(["Band"], fetch=lambda a: calls.append(a), sleep=lambda s: None)
    assert calls == [] and c.get("Band") == "Math Rock"        # never looked up again
    c.data[gn.key("Other")] = {"genre": "Rock", "source": "itunes", "ts": 1}
    c.clear(keep_manual=True)
    assert gn.GenreCache(tmp_path).get("Band") == "Math Rock" and gn.GenreCache(tmp_path).get("Other") is None
    assert c.set_manual("Band", "") is None and c.get("Band") is None      # empty removes it
    with pytest.raises(ValueError):
        c.set_manual("?", "x")


def test_facade_manual_genre(tmp_path, monkeypatch):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "files" / "config"), str(tmp_path / "cache"))
    api._stats.record({"id": "a", "title": "t", "channel": "Oasis - Topic", "duration": 200}, 60_000, "p")
    api.set_setting("genres_online", "true")
    assert json.loads(api.genres_set("Oasis", "Britpop")) == {"ok": True, "genre": "Britpop"}
    s = json.loads(api.stats_summary("all"))
    assert s["top_artists"][0]["genre"] == "Britpop" and s["genres"][0]["name"] == "Britpop"
    api.stats_clear()                                         # clearing statistics keeps the user's own corrections
    assert api._genres.get("Oasis") == "Britpop"
    assert json.loads(api.genres_set("?", "x"))["ok"] is False


def test_genre_priority_manual_then_title_then_online(tmp_path, monkeypatch):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "files" / "config"), str(tmp_path / "cache"))
    ncs = "Janji - Heroes Tonight | Progressive House | NCS - Copyright Free Music"
    api._stats.record({"id": "a", "title": ncs, "channel": "NoCopyrightSounds", "duration": 200}, 60_000, "p")
    api._stats.record({"id": "b", "title": "x", "channel": "Oasis - Topic", "duration": 200}, 30_000, "q")
    calls = []
    monkeypatch.setattr(gn, "_fetch", make_fetch(it=itunes(("Oasis", "Rock")), calls=calls))
    monkeypatch.setattr(gn.time, "sleep", nosleep)
    api.set_setting("genres_online", "true")
    json.loads(api.genres_resolve())
    assert all("Janji" not in c for c in map(str, calls))                      # the title already says it: no lookup
    g = {x["name"]: x["ms"] for x in json.loads(api.stats_summary("all"))["genres"]}
    assert g == {"Progressive House": 60_000, "Rock": 30_000}
    api.genres_set("Janji", "My Genre")
    g = {x["name"] for x in json.loads(api.stats_summary("all"))["genres"]}
    assert "My Genre" in g and "Progressive House" not in g
