"""api.py wiring of local playlists, Discover, the yt-dlp updater and offline downloads (no network)."""
import json
from pathlib import Path

import pytest

import pyusic.core.api as api
import pyusic.core.youtube as yt
from pyusic.core import download as dl


def _t(i):
    return {"id": f"v{i}", "title": f"Song {i}", "channel": "C", "duration": 90 + i, "topic": False}


@pytest.fixture(autouse=True)
def facade(tmp_path, monkeypatch):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "bundled")
    api.init(str(tmp_path / "files" / "config"), str(tmp_path / "cache"))
    api._cache = yt.ResolveCache()
    yield tmp_path


def test_local_playlist_lifecycle_through_the_facade():
    i = json.loads(api.create_playlist("Mine"))["result"]
    assert json.loads(api.add_to_playlist(i, json.dumps([_t(1), _t(2), _t(1)])))["result"] == 2
    assert [t["id"] for t in json.loads(api.local_playlist(i))["tracks"]] == ["v1", "v2"]
    assert json.loads(api.move_in_playlist(i, 0, 1))["ok"]
    assert [t["id"] for t in json.loads(api.local_playlist(i))["tracks"]] == ["v2", "v1"]
    assert json.loads(api.rename_playlist(i, "Renamed"))["ok"]
    pl = json.loads(api.playlists())["playlists"]
    cover = {"kind": "tracks", "file": "", "tracks": [{"id": "v2", "topic": False}]}      # fewer than 4 songs: a single cover
    assert pl == [{"index": 0, "name": "Renamed", "url": "", "kind": "local", "count": 2, "cover": cover}]
    assert json.loads(api.playlist_cover_set(i, "file", "x.jpg"))["ok"]
    assert json.loads(api.playlists())["playlists"][0]["cover"]["file"] == "x.jpg"
    assert json.loads(api.playlist_cover_set(i, "file", "../x"))["ok"] is False
    assert json.loads(api.remove_from_playlist(i, 0))["ok"]
    assert json.loads(api.remove_playlist(i))["ok"] and json.loads(api.playlists())["playlists"] == []


def test_local_playlist_errors_are_reported_not_raised():
    assert json.loads(api.create_playlist("  "))["ok"] is False
    assert json.loads(api.local_playlist(5))["ok"] is False


def test_remote_and_local_playlists_coexist():
    api.add_playlist("Remote", "https://www.youtube.com/playlist?list=PLx")
    api.create_playlist("Local")
    kinds = [p["kind"] for p in json.loads(api.playlists())["playlists"]]
    assert kinds == ["remote", "local"]


def test_discover_uses_recent_tracks_and_skips_the_library(monkeypatch):
    async def fake_radio(track_id, n=50):
        return [yt.Track(id="v1", title="known"), yt.Track(id="new1", title="New 1"), yt.Track(id="new2", title="New 2")]

    monkeypatch.setattr(yt, "radio", fake_radio)
    r = json.loads(api.discover())
    assert r["tracks"] == [] and r["reason"] == "no_seeds"          # nothing played yet
    api.record_played(json.dumps(_t(1)))
    api.toggle_favorite(json.dumps(_t(1)))                          # v1 is in the library now
    r = json.loads(api.discover(refresh=True))
    assert r["ok"] and sorted(t["id"] for t in r["tracks"]) == ["new1", "new2"]


def test_resolve_prefers_a_downloaded_file(facade, monkeypatch):
    folder = facade / "files" / "offline"
    (folder / "v9.m4a").write_bytes(b"x" * 10)
    r = json.loads(api.resolve("v9"))
    assert r["ok"] and r["kind"] == "file" and r["url"].startswith("file://") and r["url"].endswith("v9.m4a")


def test_download_roundtrip_with_fake_downloader(facade):
    def fake(video_id, folder, cancelled=None):
        p = Path(folder) / f"{video_id}.m4a"
        p.write_bytes(b"audio" * 100)
        return p

    api._downloads = dl.Downloads(facade / "files" / "offline", downloader=fake)
    r = json.loads(api.download(json.dumps([_t(1), _t(2)])))
    assert (r["done"], r["failed"]) == (2, 0)
    assert json.loads(api.download_progress())["running"] is False
    assert json.loads(api.download_states(json.dumps(["v1", "v7"])))["states"] == {"v1": "done", "v7": "absent"}
    assert json.loads(api.downloads_info()) == {"ok": True, "bytes": 1000, "count": 2}
    lst = json.loads(api.downloads_list())
    assert lst["ok"] and sorted(t["id"] for t in lst["tracks"]) == ["v1", "v2"]
    t1 = next(t for t in lst["tracks"] if t["id"] == "v1")
    assert t1["title"] and t1["size"] == 500 and t1["dead"] is False and "fav" in t1
    api.download_remove("v1")
    assert json.loads(api.downloads_info())["count"] == 1
    api.download_remove_all()
    assert json.loads(api.downloads_info())["bytes"] == 0


def test_ytdlp_status_and_update_gating(monkeypatch):
    st = json.loads(api.ytdlp_status())
    assert st["bundled"] == "bundled" and st["active"] is None and st["auto"] is True and st["restart_needed"] is False
    __import__("os").makedirs(api._ytdlp_dir, exist_ok=True)
    calls = []
    monkeypatch.setattr(api.ytdlp_update, "update", lambda base, probe_fn=None, now=0: calls.append(now) or
                        {"ok": True, "updated": False, "version": None, "error": None})
    assert json.loads(api.ytdlp_update_now())["skipped"] is False and len(calls) == 1      # first check is due
    api.ytdlp_update._save_state(api._ytdlp_dir, {"checked_at": __import__("time").time()})
    assert json.loads(api.ytdlp_update_now())["skipped"] is True                            # checked today
    assert json.loads(api.ytdlp_update_now(True))["skipped"] is False                       # forced
    api.set_setting("ytdlp_auto", "false")
    api.ytdlp_update._save_state(api._ytdlp_dir, {"checked_at": 0})
    assert json.loads(api.ytdlp_update_now())["skipped"] is True                            # auto-update off


def test_youtube_playlist_cover_comes_from_its_cached_songs():
    from pyusic.core.youtube import Track
    s = api._s()
    i = s.add("YT", "https://youtube.com/playlist?list=PLx")
    assert json.loads(api.playlists())["playlists"][i]["cover"]["kind"] == "none"          # never opened: nothing to draw
    s.save_cached("https://youtube.com/playlist?list=PLx", [Track(id=f"y{k}", title=f"Y{k}", channel="c", duration=9) for k in range(6)])
    c = json.loads(api.playlists())["playlists"][i]["cover"]
    assert c["kind"] == "tracks" and len(c["tracks"]) == 4
    assert json.loads(api.playlist_cover_set(i, "track", "y3"))["ok"]
    assert json.loads(api.playlists())["playlists"][i]["cover"]["tracks"] == [{"id": "y3", "topic": False}]
    assert json.loads(api.playlist_cover_set(i, "track", "nope"))["ok"] is False


def test_resolve_failure_reports_the_real_reason_and_marks_dead(monkeypatch):
    def boom(url, flat=True, end=None):
        raise RuntimeError("ERROR: [youtube] gone1: Video unavailable. This video has been removed by the uploader")
    monkeypatch.setattr(api.yt, "_extractor", boom)
    r = json.loads(api.resolve("gone1", "hls"))
    assert r["ok"] is False and "removed" in r["error"]
    out = json.loads(api.report_error("gone1", r["error"]))
    assert out["dead"] is True and api._s().is_dead("gone1")
    monkeypatch.setattr(api.yt, "_extractor", lambda *a: None)                # nothing at all: the generic message, not dead
    r = json.loads(api.resolve("quiet1", "hls"))
    assert "no playable" in r["error"] and json.loads(api.report_error("quiet1", r["error"]))["dead"] is False


def test_download_file_gives_the_path_and_title(tmp_path, monkeypatch):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "files" / "config"), str(tmp_path / "cache"))
    assert json.loads(api.download_file("nope"))["ok"] is False
    d = api._d()
    f = d.folder / "abc.m4a"
    f.write_bytes(b"x" * 10)
    d._meta["abc"] = {"title": "Song", "channel": "Band", "size": 10, "added": 1}
    r = json.loads(api.download_file("abc"))
    assert r["ok"] and r["path"].endswith("abc.m4a") and r["title"] == "Song"
