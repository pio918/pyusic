"""The JSON facade the Android app calls, exercised with a fake extractor (no network)."""
import json

import pytest

import pyusic.core.api as api
import pyusic.core.youtube as yt


def _entry(i):
    return {"id": f"vid{i}", "title": f"Song {i}", "channel": "Chan", "duration": 100 + i}


def fake_extract(url, flat=True, playlist_end=None):
    if url.startswith("ytsearch"):
        return {"title": "search", "entries": [_entry(1), _entry(2)]}
    if "list=RD" in url:
        return {"entries": [_entry(1), _entry(3)]}
    if "list=" in url:
        return {"title": "My list", "entries": [_entry(1), _entry(2)]}
    # a single video, not flat: formats like the fixture
    return json.loads(open("tests/fixtures/formats_nospc.json").read())


@pytest.fixture(autouse=True)
def facade(tmp_path, monkeypatch):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "test")
    api.init(str(tmp_path / "cfg"), str(tmp_path / "cache"))
    yt.set_extractor(fake_extract)
    api._cache = yt.ResolveCache()
    yield
    yt.set_extractor(None)


def test_search_returns_tracks_with_flags():
    r = json.loads(api.search("x"))
    assert r["ok"] and [t["id"] for t in r["tracks"]] == ["vid1", "vid2"]
    assert r["tracks"][0]["fav"] is False and r["tracks"][0]["dead"] is False


def test_favorite_roundtrip_and_flags():
    t = json.loads(api.search("x"))["tracks"][0]
    assert json.loads(api.toggle_favorite(json.dumps(t)))["fav"] is True
    assert json.loads(api.search("x"))["tracks"][0]["fav"] is True
    assert [x["id"] for x in json.loads(api.favorites())["tracks"]] == ["vid1"]


def test_playlist_is_cached_and_survives_a_network_failure():
    url = "https://www.youtube.com/playlist?list=PLabc"
    r = json.loads(api.playlist(url))
    assert r["title"] == "My list" and len(r["tracks"]) == 2

    def boom(*a, **k):
        raise RuntimeError("ERROR: offline")
    yt.set_extractor(boom)
    again = json.loads(api.playlist(url))
    assert again["ok"] and again["stale"] and len(again["tracks"]) == 2


def test_resolve_picks_a_stream_and_caches_it():
    calls = []
    inner = yt._extractor

    def counting(*a, **k):
        calls.append(a)
        return inner(*a, **k)
    yt.set_extractor(counting)
    r = json.loads(api.resolve("vid1"))
    assert r["ok"] and r["url"].startswith("https://") and r["kind"] in ("opus", "hls")
    api.resolve("vid1")
    assert len(calls) == 1          # second call came from the cache


def test_permanent_error_marks_dead_transient_does_not():
    assert json.loads(api.report_error("a", "video unavailable"))["dead"] is True
    assert json.loads(api.report_error("b", "network problem"))["dead"] is False
    t = {"id": "a", "title": "t"}
    assert json.loads(api.toggle_favorite(json.dumps(t)))["ok"]
    assert json.loads(api.favorites())["tracks"][0]["dead"] is True
    api.report_played("a")
    assert json.loads(api.favorites())["tracks"][0]["dead"] is False


def test_playlists_and_settings():
    api.add_playlist("Mine", "https://example/list")
    assert json.loads(api.playlists())["playlists"][0]["name"] == "Mine"
    api.set_setting("stream", json.dumps("hls"))
    assert json.loads(api.setting("stream")) == "hls"
    api.remove_playlist(0)
    assert json.loads(api.playlists())["playlists"] == []
