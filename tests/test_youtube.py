import json
from pathlib import Path

import pytest

from pyusic.core import youtube as yt


def test_clean_strips_emoji_keeps_accents():
    assert yt.clean("Donne Ricche 🔥 – Tony") == "Donne Ricche – Tony"
    assert yt.clean("Café ☕ del Mar") == "Café del Mar"


def test_track_skips_private_and_deleted():
    assert yt._track({"id": "a", "title": "[Private video]"}) is None
    assert yt._track({"id": "a", "title": "[Deleted video]"}) is None
    assert yt._track({"title": "no id"}) is None


def test_track_strips_topic_suffix_and_reads_duration():
    t = yt._track({"id": "abc", "title": "Song", "channel": "Artist - Topic", "duration": 123.9})
    assert (t.channel, t.duration) == ("Artist", 123)


def test_parse_single_video_and_playlist():
    title, tr = yt._parse({"id": "a", "title": "One"})
    assert title == "One" and [t.id for t in tr] == ["a"]
    title, tr = yt._parse({"title": "List", "entries": [{"id": "a", "title": "A"}, None, {"id": "b", "title": "B"}]})
    assert title == "List" and [t.id for t in tr] == ["a", "b"]


def test_track_url():
    assert yt.Track("abc", "x").url == "https://www.youtube.com/watch?v=abc"
    assert yt.Track("local:/m/a.m4a", "x").url == "/m/a.m4a"


def test_safe_name():
    assert yt.safe_name('a/b:c*"d') == "abcd"
    assert yt.safe_name("") == "playlist"


def test_is_local_path():
    assert yt.is_local_path("/tmp") and yt.is_local_path("~/Music")
    assert not yt.is_local_path("https://youtube.com/playlist?list=x")


def test_offline_index_for(tmp_path):
    (tmp_path / "001 - Song [abcdefghijk].m4a").write_bytes(b"x")
    (tmp_path / "notes.txt").write_text("x")
    assert list(yt.offline_index_for(tmp_path)) == ["abcdefghijk"]


def test_store_roundtrip(tmp_path, monkeypatch):
    monkeypatch.setattr(yt, "CONFIG_DIR", tmp_path / "cfg")
    monkeypatch.setattr(yt, "CACHE_DIR", tmp_path / "cache")
    s = yt.Store()
    i = s.add("Mix", "https://x/list")
    assert s.add("Mix 2", "https://x/list") == i and s.playlists[i]["name"] == "Mix 2"
    s.save_cached("https://x/list", [yt.Track("a", "A", "ch", 10)])
    assert yt.Store().load_cached("https://x/list")[0][0].title == "A"
    s.remove(i)
    assert yt.Store().playlists == []


def test_update_hint():
    assert yt.update_hint("/usr/bin/yt-dlp") == "sudo pacman -Syu yt-dlp"
    assert yt.update_hint("/home/u/.local/bin/yt-dlp") is None


FIX = Path(__file__).parent / "fixtures"


def _load(name):
    return json.loads((FIX / name).read_text())


def test_pick_streams_with_spc():
    r = yt.pick_streams(_load("formats_spc.json"))
    assert r.opus_refused is True
    assert r.hls.url.endswith("/234")                       # last HLS entry = best
    assert "itag=251" in r.opus.url                         # last direct entry = best
    assert r.opus.user_agent.startswith("Mozilla/")
    assert r.hls.user_agent.startswith("Mozilla/")


def test_pick_streams_without_spc():
    r = yt.pick_streams(_load("formats_nospc.json"))
    assert r.opus_refused is False
    assert "itag=251" in r.opus.url and "spc" not in r.opus.url
    assert r.hls.url.endswith("/234")


def test_pick_streams_skips_storyboards():
    data = {"formats": [{"format_id": "sb0", "protocol": "mhtml", "vcodec": "none", "acodec": "none",
                         "url": "https://rr1.example/sb0"}]}
    assert yt.pick_streams(data) is None                     # storyboards are not audio
    data["formats"].append({"format_id": "233", "protocol": "m3u8_native", "vcodec": "none",
                            "acodec": None, "url": "https://manifest.example/hls/233"})
    assert yt.pick_streams(data).hls.url.endswith("/233")


def test_pick_streams_without_audio_is_none():
    assert yt.pick_streams({"formats": []}) is None
    assert yt.pick_streams({}) is None
    video_only = {"formats": [{"format_id": "137", "protocol": "https", "vcodec": "avc1", "acodec": "none",
                               "url": "https://rr1.example/v"}]}
    assert yt.pick_streams(video_only) is None
    no_url = {"formats": [{"format_id": "251", "protocol": "https", "vcodec": "none", "acodec": "opus"}]}
    assert yt.pick_streams(no_url) is None


def test_pick_streams_user_agent_defaults_empty():
    data = {"formats": [{"format_id": "251", "protocol": "https", "vcodec": "none", "acodec": "opus",
                         "url": "https://rr1.example/videoplayback?itag=251"}]}
    assert yt.pick_streams(data).opus.user_agent == ""


def _res(opus_url=None, hls=True):
    opus = yt.Stream(opus_url, "UA") if opus_url else None
    h = yt.Stream("https://manifest.example/hls/234", "UA") if hls else None
    return yt.Resolution(opus, h, 0.0)


@pytest.mark.parametrize("mode, res, expected", [
    # with spc: auto goes HLS, explicit modes unchanged
    ("auto", _res("https://rr1.example/v?itag=251&spc=x"), "hls"),
    ("opus", _res("https://rr1.example/v?itag=251&spc=x"), "opus"),
    ("hls", _res("https://rr1.example/v?itag=251&spc=x"), "hls"),
    # without spc: auto and opus go direct, hls still HLS
    ("auto", _res("https://rr1.example/v?itag=251"), "opus"),
    ("opus", _res("https://rr1.example/v?itag=251"), "opus"),
    ("hls", _res("https://rr1.example/v?itag=251"), "hls"),
    # no HLS: hls falls back to opus
    ("auto", _res("https://rr1.example/v?itag=251", hls=False), "opus"),
    ("opus", _res("https://rr1.example/v?itag=251", hls=False), "opus"),
    ("hls", _res("https://rr1.example/v?itag=251", hls=False), "opus"),
    # no opus: opus falls back to hls, auto goes hls
    ("auto", _res(None), "hls"),
    ("opus", _res(None), "hls"),
    ("hls", _res(None), "hls"),
    # unknown mode behaves like auto
    ("bogus", _res("https://rr1.example/v?itag=251&spc=x"), "hls"),
    ("bogus", _res("https://rr1.example/v?itag=251"), "opus"),
])
def test_choose_table(mode, res, expected):
    stream, kind = yt.choose(res, mode)
    assert kind == expected
    assert stream is (res.hls if expected == "hls" else res.opus)


def test_choose_none_only_when_nothing_playable():
    assert yt.choose(_res(None, hls=False), "auto") is None
    assert yt.choose(_res(None, hls=False), "hls") is None


def test_resolve_cache_ttl(monkeypatch):
    c = yt.ResolveCache()
    res = _res("https://rr1.example/v?itag=251")
    res.at = 1000.0
    monkeypatch.setattr(yt.time, "time", lambda: 1000.0)
    c.put("a", res)
    assert c.get("a") is res and c.get("missing") is None
    monkeypatch.setattr(yt.time, "time", lambda: 1000.0 + yt.ResolveCache.TTL - 1)
    assert c.get("a") is res
    monkeypatch.setattr(yt.time, "time", lambda: 1000.0 + yt.ResolveCache.TTL + 1)
    assert c.get("a") is None


def test_resolve_cache_eviction_and_drop(monkeypatch):
    monkeypatch.setattr(yt.time, "time", lambda: 1000.0)
    c = yt.ResolveCache()
    for i in range(12):
        c.put(f"id{i}", _res("https://rr1.example/v?itag=251"))
    assert len(c._d) == yt.ResolveCache.MAX
    assert c.get("id11") and c.get("id3") is None and c.get("id0") is None   # oldest four dropped
    c.put("id4", _res(None))                                 # re-put moves it to newest
    c.put("id12", _res(None))                                # now id5 is the oldest
    assert c.get("id4") is not None and c.get("id5") is None
    c.drop("id4")
    assert c.get("id4") is None
    c.drop("never-there")                                    # no error


def T(title, channel="", topic=False):
    return yt.Track(title, title, channel, 100, topic)


def test_rank_demotes_karaoke_and_slowed_but_keeps_them():
    ts = [T("Song (slowed + reverb)"), T("Song karaoke"), T("Song official")]
    out = yt.rank_results(ts, "song")
    assert [t.title for t in out] == ["Song official", "Song karaoke", "Song (slowed + reverb)"]   # two flags rank below one


def test_rank_does_not_demote_what_the_query_asks_for():
    ts = [T("Song"), T("Song karaoke")]
    assert [t.title for t in yt.rank_results(ts, "song karaoke")] == ["Song", "Song karaoke"]


def test_rank_prefers_topic_channels_and_is_stable():
    ts = [T("A"), T("B", "Artist", topic=True), T("C")]
    assert [t.title for t in yt.rank_results(ts, "x")] == ["B", "A", "C"]


def test_rank_matching_channel_goes_up():
    ts = [T("Other thing", "Someone"), T("Donne Ricche", "TonyPitony")]
    assert yt.rank_results(ts, "tonypitony donne ricche")[0].channel == "TonyPitony"


def test_track_topic_flag_and_old_cache_still_loads():
    assert yt._track({"id": "a", "title": "S", "channel": "Art - Topic"}).topic is True
    assert yt._track({"id": "a", "title": "S", "channel": "Art"}).topic is False
    assert yt.Track(**{"id": "a", "title": "S", "channel": "c", "duration": 1}).topic is False


def test_favorites_toggle_and_persist(tmp_path, monkeypatch):
    monkeypatch.setattr(yt, "CONFIG_DIR", tmp_path / "cfg")
    monkeypatch.setattr(yt, "CACHE_DIR", tmp_path / "cache")
    s = yt.Store()
    tr = yt.Track("a", "A", "ch", 10)
    assert s.toggle_fav(tr) is True and s.is_fav("a")
    assert [t.id for t in yt.Store().favorites] == ["a"]       # saved
    assert s.toggle_fav(tr) is False and not yt.Store().favorites


def test_media_title_folds_in_the_channel_only_when_it_adds_something():
    assert yt.Track("a", "TonyPitony - Donne Ricche", "TonyPitony").media_title == "TonyPitony - Donne Ricche"
    assert yt.Track("a", "Donne Ricche", "TonyPitony").media_title == "Donne Ricche · TonyPitony"
    assert yt.Track("a", "Donne Ricche").media_title == "Donne Ricche"


def test_radio_passes_playlist_end_before_url(monkeypatch):
    seen = {}

    async def fake(*args):
        seen["args"] = args
        return {"entries": [{"id": "abc", "title": "Seed"}, {"id": "def", "title": "Next"}]}

    monkeypatch.setattr(yt, "_ytdlp_json", fake)
    import asyncio
    tracks = asyncio.run(yt.radio("abc", 2))
    assert [t.id for t in tracks] == ["abc", "def"]
    assert seen["args"] == ("--playlist-end", "2",
                            "https://www.youtube.com/watch?v=abc&list=RDabc")


def test_radio_empty_raises(monkeypatch):
    import asyncio

    async def fake(*args):
        return {"entries": []}

    monkeypatch.setattr(yt, "_ytdlp_json", fake)
    with pytest.raises(yt.YtError, match="No radio found"):
        asyncio.run(yt.radio("abc"))


def test_dead_tracks_persist_and_revive(tmp_path, monkeypatch):
    monkeypatch.setattr(yt, "CONFIG_DIR", tmp_path / "cfg")
    monkeypatch.setattr(yt, "CACHE_DIR", tmp_path / "cache")
    s = yt.Store()
    assert not s.is_dead("a") and s.dead == {}
    s.mark_dead("a", "video unavailable")
    assert s.is_dead("a") and yt.Store().dead == {"a": "video unavailable"}   # saved
    s.revive("zz")                                                             # absent: no-op
    s.revive("a")
    assert not s.is_dead("a") and yt.Store().dead == {}


def test_dead_tracks_cap_drops_oldest(tmp_path, monkeypatch):
    monkeypatch.setattr(yt, "CONFIG_DIR", tmp_path / "cfg")
    monkeypatch.setattr(yt, "CACHE_DIR", tmp_path / "cache")
    s = yt.Store()
    for i in range(yt.Store.DEAD_MAX + 2):
        s.mark_dead(f"id{i}", "video unavailable")
    loaded = yt.Store().dead
    assert len(loaded) == yt.Store.DEAD_MAX
    assert "id0" not in loaded and "id1" not in loaded and f"id{yt.Store.DEAD_MAX + 1}" in loaded


def test_dead_key_missing_or_malformed_is_tolerated(tmp_path, monkeypatch):
    monkeypatch.setattr(yt, "CONFIG_DIR", tmp_path / "cfg")
    monkeypatch.setattr(yt, "CACHE_DIR", tmp_path / "cache")
    cfg = tmp_path / "cfg"
    cfg.mkdir(parents=True)
    (cfg / "library.json").write_text('{"playlists": []}')
    assert yt.Store().dead == {}
    (cfg / "library.json").write_text('{"dead": ["a", "b"]}')
    assert yt.Store().dead == {}
    (cfg / "library.json").write_text('{"dead": {"a": "video unavailable"}}')
    assert yt.Store().is_dead("a")


def test_pick_streams_survives_non_dict_output():
    # yt-dlp prints `null` (or a list) for a removed/private video
    for bad in (None, [], "x", 3):
        assert yt.pick_streams(bad) is None


def test_store_uses_injected_directories(tmp_path):
    """The core must not depend on XDG paths: Android passes its own folders."""
    cfg, cache = tmp_path / "a" / "cfg", tmp_path / "a" / "cache"
    store = yt.Store(config_dir=cfg, cache_dir=cache)
    assert store.file == cfg / "library.json"
    assert store._list_file("https://example/list").parent == cache / "lists"
    assert (cache / "lists").is_dir() and (cache / "thumbs").is_dir()


def test_library_json_is_versioned_and_keeps_device_id(tmp_path):
    a = yt.Store(tmp_path / "c", tmp_path / "k")
    a.add("x", "https://example/list")
    data = json.loads(a.file.read_text())
    assert data["schema_version"] == yt.SCHEMA_VERSION and data["device_id"] == a.device_id and data["modified"] > 0
    b = yt.Store(tmp_path / "c", tmp_path / "k")
    assert b.device_id == a.device_id and b.playlists[0]["url"] == "https://example/list"


def test_old_library_without_new_fields_loads_and_unknown_keys_survive(tmp_path):
    cfg = tmp_path / "c"
    cfg.mkdir()
    (cfg / "library.json").write_text(json.dumps({"playlists": [{"name": "old", "url": "u"}], "future": {"a": 1}}))
    s = yt.Store(cfg, tmp_path / "k")
    assert s.playlists[0]["name"] == "old" and s.device_id
    s.save()
    data = json.loads((cfg / "library.json").read_text())
    assert data["future"] == {"a": 1} and data["schema_version"] == 1
