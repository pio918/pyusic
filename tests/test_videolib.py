import json

from pyusic.core.videolib import VideoLibrary


def video(vid="a", duration=600, **kw):
    return {"id": vid, "title": "T " + vid, "channel": "Chan", "duration": duration, **kw}


def test_resume_position_and_order(tmp_path):
    lib = VideoLibrary(tmp_path)
    lib.progress(video("a"), 100)
    lib.progress(video("b"), 200)
    lib.progress(video("a"), 120)
    assert [(v["id"], v["position"]) for v in VideoLibrary(tmp_path).recent()] == [("a", 120), ("b", 200)]


def test_start_and_end_do_not_resume(tmp_path):
    lib = VideoLibrary(tmp_path)
    lib.progress(video("a"), 5)
    assert lib.entry("a")["position"] == 0 and not lib.entry("a")["finished"]
    lib.progress(video("a"), 590)
    assert lib.entry("a")["position"] == 0 and lib.entry("a")["finished"]
    lib.progress(video("short", duration=60), 45)           # short videos: only the last 5% counts as the end
    assert lib.entry("short")["position"] == 45
    lib.progress(video("live", duration=0), 900)
    assert lib.entry("live")["position"] == 900 and not lib.entry("live")["finished"]


def test_missing_fields_keep_the_known_ones(tmp_path):
    lib = VideoLibrary(tmp_path)
    lib.progress(video("a"), 100)
    lib.progress({"id": "a"}, 130)
    assert (lib.entry("a")["title"], lib.entry("a")["duration"]) == ("T a", 600)
    lib.progress({}, 10)
    lib.remove("a")
    assert lib.recent() == []


def test_searches(tmp_path):
    lib = VideoLibrary(tmp_path)
    for q in ("one", "two", " ONE ", ""):
        lib.add_search(q)
    assert lib.searches() == ["ONE", "two"]
    lib.remove_search("two")
    assert lib.searches() == ["ONE"]
    lib.remove_search()
    assert lib.searches() == []


def test_preferences_and_unknown_keys(tmp_path):
    (tmp_path / "video.json").write_text(json.dumps({"future": 1, "quality": 720}))
    lib = VideoLibrary(tmp_path)
    assert lib.quality == 720
    lib.set_quality(0)
    lib.set_audio_only("Some Show", True)
    lib.set_audio_only("Some Show", True)
    again = VideoLibrary(tmp_path)
    assert again.audio_only("some show") and again.quality == 0 and again.data["future"] == 1
    again.set_audio_only("Some Show", False)
    assert not again.audio_only("Some Show")


def test_broken_file_is_set_aside(tmp_path):
    (tmp_path / "video.json").write_text("{nope")
    assert VideoLibrary(tmp_path).recent() == []
    assert list(tmp_path.glob("video.corrupt-*.json"))


def test_clear(tmp_path):
    lib = VideoLibrary(tmp_path)
    lib.progress(video("a"), 100)
    lib.set_quality(720)
    lib.clear()
    assert lib.recent() == [] and lib.quality == 0 and not (tmp_path / "video.json").exists()


def test_favorites_and_feed(tmp_path):
    now = [1000.0]
    lib = VideoLibrary(tmp_path, clock=lambda: now[0])
    assert not lib.feed()["stale"]                                   # no favorites: nothing to ask
    lib.set_favorite({"id": "c1", "name": "One", "followers": 3}, True)
    lib.set_favorite({"id": "c2", "name": "Two"}, True)
    assert lib.feed()["stale"] and lib.is_favorite("c1")
    lib.set_feed({"c1": [{"id": "a", "channel_id": "c1", "published": 10}], "c2": [{"id": "b", "channel_id": "c2", "published": 20}]})
    assert [v["id"] for v in lib.feed()["videos"]] == ["b", "a"] and not lib.feed()["stale"]
    lib.set_favorite({"id": "c1"}, True)                             # again, without details: they are kept
    assert [(c["id"], c["name"], c["followers"]) for c in lib.channels()] == [("c1", "One", 3), ("c2", "Two", 0)]
    assert not lib.feed()["stale"]
    lib.set_feed({"c1": [{"id": "a2", "channel_id": "c1", "published": 30}]})     # c2 failed: its videos stay
    assert [v["id"] for v in lib.feed()["videos"]] == ["a2", "b"]
    now[0] += 3600
    assert VideoLibrary(tmp_path, clock=lambda: now[0]).feed()["stale"]
    lib.set_favorite({"id": "c2"}, False)
    assert [v["id"] for v in lib.feed()["videos"]] == ["a2"] and not lib.is_favorite("c2")


def test_page_size(tmp_path):
    lib = VideoLibrary(tmp_path)
    assert lib.page_size == 20
    lib.set_page_size(50)
    lib.set_page_size(999)
    assert VideoLibrary(tmp_path).page_size == 50
