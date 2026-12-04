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
