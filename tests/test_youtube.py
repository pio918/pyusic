from pyusic import youtube as yt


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


def test_pick_stream():
    one = {"requested_formats": [{"url": "https://x/a", "http_headers": {"User-Agent": "UA"}}]}
    r = yt.pick_stream(one, "bestaudio/best")
    assert (r.url, r.user_agent) == ("https://x/a", "UA")
    assert yt.pick_stream({"requested_formats": [{"url": "a"}, {"url": "b"}]}, "f") is None   # video+audio
    assert yt.pick_stream({"url": "https://x/b", "http_headers": {}}, "f").user_agent == ""
    assert yt.pick_stream({"url": "manifest.mpd"}, "f") is None


def test_resolve_cache_ttl_format_and_size(monkeypatch):
    c = yt.ResolveCache()
    r = yt.Resolved("https://x", "UA", "F", 1000.0)
    monkeypatch.setattr(yt.time, "time", lambda: 1000.0)
    c.put("a", r)
    assert c.get("a", "F") is r and c.get("a", "other") is None
    monkeypatch.setattr(yt.time, "time", lambda: 1000.0 + yt.ResolveCache.TTL + 1)
    assert c.get("a", "F") is None
    monkeypatch.setattr(yt.time, "time", lambda: 1000.0)
    for i in range(12):
        c.put(f"id{i}", yt.Resolved("https://x", "", "F", 1000.0))
    assert len(c._d) == yt.ResolveCache.MAX and c.get("id11", "F") and not c.get("id0", "F")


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
