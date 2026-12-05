"""Backup / restore (core/backup.py): pure, offline."""
import json

import pytest

import pyusic.core.api as api
import pyusic.core.backup as bk
import pyusic.core.localplaylist as lp
from pyusic.core.youtube import Store, Track


def T(i):
    return Track(id=i, title=f"t{i}", channel="c", duration=10)


def make(tmp_path, name):
    return Store(tmp_path / name / "cfg", tmp_path / name / "cache")


@pytest.fixture
def src(tmp_path):
    s = make(tmp_path, "src")
    s.add("Remote", "https://youtube.com/playlist?list=PL1")
    i = lp.create(s, "Mine")
    lp.add_tracks(s, i, [T("a"), T("b")])
    s.favorites = [T("a"), T("f")]
    s.dead = {"x": "gone"}
    s.settings.update({"theme": "nord", "search_history": ["foo", "bar"], "recent_tracks": [{"id": "a", "title": "A"}]})
    s.save()
    return s


def test_roundtrip_replace(tmp_path, src):
    dst = make(tmp_path, "dst")
    data = bk.parse(bk.dumps(bk.export_data(src)))
    r = bk.import_data(dst, data, "replace")
    assert r["playlists_added"] == 2 and r["favorites_added"] == 2
    d2 = Store(dst.config_dir, dst.cache_dir)               # reloaded from disk
    assert [p["name"] for p in d2.playlists] == ["Remote", "Mine"]
    assert [t["id"] for t in d2.playlists[1]["tracks"]] == ["a", "b"]
    assert [t.id for t in d2.favorites] == ["a", "f"] and d2.dead == {"x": "gone"}
    assert d2.settings["theme"] == "nord" and d2.settings["search_history"] == ["foo", "bar"]


def test_replace_makes_a_safety_copy(tmp_path, src):
    dst = make(tmp_path, "dst")
    dst.favorites = [T("old")]
    dst.save()
    r = bk.import_data(dst, bk.export_data(src), "replace")
    assert r["safety_copy"]
    assert [t["id"] for t in json.loads(open(r["safety_copy"]).read())["favorites"]] == ["old"]


def test_safety_copies_are_capped(tmp_path, src, monkeypatch):
    dst = make(tmp_path, "dst")
    dst.save()
    clock = iter(range(1000, 1100))
    monkeypatch.setattr(bk.time, "time", lambda: next(clock))
    for _ in range(6):
        bk.import_data(dst, bk.export_data(src, now=1), "replace")
    assert len(list(dst.config_dir.glob("library.before-import-*.json"))) == 3


def test_merge_is_idempotent_and_keeps_device_settings(tmp_path, src):
    dst = make(tmp_path, "dst")
    dst.settings.update({"theme": "mocha", "search_history": ["zzz", "foo"]})
    lp.add_tracks(dst, lp.create(dst, "Mine"), [T("c")])
    dst.favorites = [T("f")]
    data = bk.export_data(src)
    r1 = bk.import_data(dst, data, "merge")
    r2 = bk.import_data(dst, data, "merge")
    assert r1["playlists_added"] == 1 and r1["favorites_added"] == 1
    assert r2["playlists_added"] == 0 and r2["favorites_added"] == 0
    mine = next(p for p in dst.playlists if p["name"] == "Mine")
    assert [t["id"] for t in mine["tracks"]] == ["c", "a", "b"]
    assert sum(p["name"] == "Remote" for p in dst.playlists) == 1
    assert [t.id for t in dst.favorites] == ["f", "a"]
    assert dst.settings["theme"] == "mocha"                  # device keeps its own
    assert dst.settings["search_history"] == ["zzz", "foo", "bar"]


@pytest.mark.parametrize("bad", ["", "nope", "[]", "{}", json.dumps({"app": "other", "backup_version": 1, "library": {}}),
                                 json.dumps({"app": "pyusic", "backup_version": 99, "library": {}}),
                                 json.dumps({"app": "pyusic", "backup_version": 1, "library": {"playlists": "x"}}),
                                 json.dumps({"app": "pyusic", "backup_version": 1, "library": {"favorites": [{"id": 1}]}})])
def test_parse_rejects_bad_files(bad):
    with pytest.raises(ValueError):
        bk.parse(bad)


def test_unknown_library_keys_and_extra_track_fields_do_not_break(tmp_path, src):
    data = bk.export_data(src)
    data["library"]["future_key"] = 1
    data["library"]["favorites"][0]["new_field"] = "x"
    dst = make(tmp_path, "dst")
    bk.import_data(dst, bk.parse(json.dumps(data)), "replace")
    assert len(dst.favorites) == 2


def test_summary(src):
    s = bk.summary(bk.export_data(src, now=5))
    assert s["playlists"] == 2 and s["local_playlists"] == 1 and s["tracks"] == 2 and s["favorites"] == 2 and s["exported_at"] == 5


def test_invalid_mode(tmp_path, src):
    with pytest.raises(ValueError):
        bk.import_data(make(tmp_path, "d"), bk.export_data(src), "overwrite")


def test_facade(tmp_path, monkeypatch):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "files" / "config"), str(tmp_path / "cache"))
    api._s().favorites = [T("a")]
    r = json.loads(api.backup_export())
    assert r["ok"] and r["name"].startswith("pyusic-backup-") and r["summary"]["favorites"] == 1
    assert api._s().settings["last_backup"] > 0
    assert json.loads(api.backup_inspect(r["text"]))["summary"]["favorites"] == 1
    assert json.loads(api.backup_inspect("junk"))["ok"] is False
    assert json.loads(api.backup_import(r["text"], "merge"))["ok"]
    assert json.loads(api.backup_import("junk", "merge"))["error"] == "not a Pyusic backup"


def test_tui_cli(tmp_path, src, capsys):
    from pyusic.tui.app import backup_cli
    f = tmp_path / "b.json"
    assert backup_cli(["export", str(f)], src) == 0
    dst = make(tmp_path, "dst")
    assert backup_cli(["import", str(f)], dst) == 0
    assert len(dst.playlists) == 2
    assert backup_cli(["import", str(tmp_path / "missing.json")], dst) == 1
    f.write_text("junk")
    assert backup_cli(["import", str(f), "--replace"], dst) == 1
    assert backup_cli([], dst) == 2
    assert "backup failed" in capsys.readouterr().out


# ---- statistics inside the backup ----

def listen(tmp_path, name, plays):
    from pyusic.core.stats import Stats
    t = [1_700_000_000.0]
    st = Stats(tmp_path / name / "stats", clock=lambda: t[0])
    for tid, pid in plays:
        t[0] += 100
        st.record({"id": tid, "title": tid.upper(), "channel": "Band", "duration": 200}, 40_000, pid)
    return st


def test_stats_roundtrip_replace_and_merge(tmp_path, src):
    a = listen(tmp_path, "a", [("x", "p1"), ("y", "p2")])
    data = bk.parse(bk.dumps(bk.export_data(src, stats=a)))
    sm = bk.summary(data)
    assert sm["stats_events"] == 2 and sm["stats_plays"] == 2
    # replace: the device's own log is swapped (and kept as a copy)
    b = listen(tmp_path, "b", [("z", "q1")])
    r = bk.import_data(make(tmp_path, "d1"), data, "replace", stats=b)
    assert r["stats_added"] == 2
    assert b.summary("all")["plays"] == 2 and {t["id"] for t in b.summary("all")["top_tracks"]} == {"x", "y"}
    assert list(b.dir.glob("events.before-import-*.jsonl"))
    # merge: only unseen events are added; doing it twice adds nothing
    c = listen(tmp_path, "c", [("z", "q1")])
    assert bk.import_data(make(tmp_path, "d2"), data, "merge", stats=c)["stats_added"] == 2
    assert bk.import_data(make(tmp_path, "d2"), data, "merge", stats=c)["stats_added"] == 0
    assert c.summary("all")["plays"] == 3
    assert Stats_reload(c).summary("all")["plays"] == 3          # survives a reload from disk


def Stats_reload(st):
    from pyusic.core.stats import Stats
    return Stats(st.dir)


def test_old_backup_leaves_stats_alone_and_bad_events_are_skipped(tmp_path, src):
    mine = listen(tmp_path, "m", [("k", "p")])
    old = bk.parse(bk.dumps(bk.export_data(src)))               # no "stats" key
    assert bk.import_data(make(tmp_path, "d"), old, "replace", stats=mine)["stats_added"] == 0
    assert mine.summary("all")["plays"] == 1
    bad = bk.export_data(src, stats=listen(tmp_path, "g", [("x", "p")]))
    bad["stats"]["events"] += [{"junk": 1}, "x", {**bad["stats"]["events"][0], "ms": -5}]
    assert bk.import_data(make(tmp_path, "d3"), bk.parse(json.dumps(bad)), "merge", stats=mine)["stats_added"] == 1
    bad["stats"] = {"events": "nope"}
    with pytest.raises(ValueError):
        bk.parse(json.dumps(bad))


def test_facade_exports_and_imports_stats(tmp_path, monkeypatch):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "cfg"), str(tmp_path / "cache"))
    api.stats_record(json.dumps({"id": "x", "title": "X", "channel": "Band", "duration": 200}), 40_000, "p1")
    out = json.loads(api.backup_export())
    assert out["summary"]["stats_events"] == 1
    api.stats_clear()
    r = json.loads(api.backup_import(out["text"], "merge"))
    assert r["ok"] and r["stats_added"] == 1
    assert json.loads(api.stats_summary("all"))["plays"] == 1


def test_stats_cli(tmp_path, capsys):
    from pyusic.tui.app import stats_cli
    s = make(tmp_path, "cli")
    from pyusic.core.stats import Stats
    st = Stats(s.config_dir / "stats")
    st.record({"id": "x", "title": "X", "channel": "Band", "duration": 200}, 120_000, "p")
    assert stats_cli(["all"], s) == 0
    out = capsys.readouterr().out
    assert "2 min" in out and "Band" in out and "X - Band" in out
    assert stats_cli(["nope"], s) == 2


def test_wipe_all(tmp_path, monkeypatch):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "files" / "config"), str(tmp_path / "cache"))
    s = api._s()
    s.favorites = [T("a")]
    s.add("Remote", "https://youtube.com/playlist?list=PL1")
    s.save_cached("https://youtube.com/playlist?list=PL1", [T("z")])
    s.settings.update(theme="nord", genres_online=True)
    s.save()
    api._stats.record({"id": "x", "title": "X", "channel": "B", "duration": 200}, 60_000, "p")
    api._genres.set_manual("B", "Rock")
    old_id = s.device_id
    (s.config_dir / "library.before-import-1.json").write_text("{}")
    r = json.loads(api.wipe_all())
    assert r["ok"]
    assert s.playlists == [] and s.favorites == [] and s.settings["volume"] == 70 and "theme" not in s.settings and s.device_id != old_id
    assert json.loads(api.stats_summary("all"))["total_plays"] == 0 and api._genres.get("B") is None
    assert not (s.config_dir / "library.json").exists() and not list(s.config_dir.glob("library.before-import-*"))
    assert not list((s.cache_dir / "lists").glob("*"))
    again = Store(s.config_dir, s.cache_dir)             # a restart sees an empty library
    assert again.playlists == [] and again.favorites == []
    api.set_setting("theme", '"mocha"')                   # and the core keeps working afterwards
    assert json.loads(api.playlists())["playlists"] == []
