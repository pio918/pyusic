"""Local playlists (core/localplaylist.py): file-backed, offline."""
import json

import pytest

import pyusic.core.localplaylist as lp
from pyusic.core.youtube import Store, Track


@pytest.fixture
def store(tmp_path):
    return Store(tmp_path / "cfg", tmp_path / "cache")


def reload(store):
    return Store(store.config_dir, store.cache_dir)


def T(i, **kw):
    return Track(id=i, title=f"t{i}", channel="ch", duration=10, **kw)


def test_create_and_roundtrip(store):
    i = lp.create(store, "  Mix  ")
    assert i == 0
    lp.add_tracks(store, i, [T("a", topic=True), {"id": "b", "title": "B"}])
    s2 = reload(store)
    p = s2.playlists[0]
    assert p["name"] == "Mix" and "url" not in p and isinstance(p["modified"], float)
    assert [t["id"] for t in p["tracks"]] == ["a", "b"]
    assert p["tracks"][0]["topic"] is True and p["tracks"][1]["duration"] == 0
    assert lp.get_tracks(s2, 0) == [T("a", topic=True), Track(id="b", title="B")]
    assert json.loads(s2.file.read_text())["schema_version"] == 1


def test_create_name_rules(store):
    lp.create(store, "A")
    for bad in ("", "   ", "a", None):
        with pytest.raises(ValueError):
            lp.create(store, bad)
    assert len(store.playlists) == 1


def test_rename_delete(store):
    lp.create(store, "A")
    lp.create(store, "B")
    lp.rename(store, 0, "A")            # same name for itself is fine
    lp.rename(store, 0, "C")
    with pytest.raises(ValueError):
        lp.rename(store, 0, "b")
    lp.delete(store, 0)
    assert [p["name"] for p in reload(store).playlists] == ["B"]


def test_add_duplicates(store):
    lp.create(store, "A")
    assert lp.add_tracks(store, 0, [T("a"), T("a"), T("b")]) == 2
    assert lp.add_tracks(store, 0, [T("a")]) == 0
    assert [t.id for t in lp.get_tracks(store, 0)] == ["a", "b"]
    with pytest.raises(ValueError):
        lp.add_tracks(store, 0, [{"title": "no id"}])


def test_remove_and_move(store):
    lp.create(store, "A")
    lp.add_tracks(store, 0, [T(c) for c in "abcd"])
    lp.move_track(store, 0, 0, 2)
    assert [t.id for t in lp.get_tracks(store, 0)] == ["b", "c", "a", "d"]
    lp.move_track(store, 0, 3, 0)
    assert [t.id for t in lp.get_tracks(store, 0)] == ["d", "b", "c", "a"]
    lp.remove_track(store, 0, 1)
    assert [t["id"] for t in reload(store).playlists[0]["tracks"]] == ["d", "c", "a"]


def test_invalid_indexes(store):
    lp.create(store, "A")
    lp.add_tracks(store, 0, [T("a")])
    for call in (lambda: lp.rename(store, 5, "x"), lambda: lp.delete(store, -1), lambda: lp.add_tracks(store, 1, []),
                 lambda: lp.get_tracks(store, 9), lambda: lp.remove_track(store, 0, 1),
                 lambda: lp.move_track(store, 0, 0, 1), lambda: lp.move_track(store, 0, -1, 0),
                 lambda: lp.remove_track(store, 0, True), lambda: lp.delete(store, "0")):
        with pytest.raises(ValueError):
            call()
    assert len(store.playlists[0]["tracks"]) == 1


def test_backward_compat_remote_and_unknown_keys(tmp_path):
    cfg = tmp_path / "cfg"
    cfg.mkdir()
    (cfg / "library.json").write_text(json.dumps({
        "schema_version": 1, "device_id": "dev1", "modified": 5.0, "future_key": {"x": [1]},
        "playlists": [{"name": "Remote", "url": "https://youtube.com/playlist?list=PL1", "extra": 7}],
        "favorites": [], "settings": {"volume": 33}}))
    s = Store(cfg, tmp_path / "cache")
    i = lp.create(s, "Local")
    lp.add_tracks(s, i, [T("a")])
    with pytest.raises(ValueError):
        lp.rename(s, 0, "x")            # remote entries are not editable here
    with pytest.raises(ValueError):
        lp.delete(s, 0)
    data = json.loads((cfg / "library.json").read_text())
    assert data["future_key"] == {"x": [1]} and data["device_id"] == "dev1" and data["schema_version"] == 1
    assert data["modified"] > 5.0 and data["settings"]["volume"] == 33
    assert data["playlists"][0] == {"name": "Remote", "url": "https://youtube.com/playlist?list=PL1", "extra": 7}
    assert lp.list_summaries(reload(s)) == [
        {"index": 0, "name": "Remote", "kind": "remote", "count": None},
        {"index": 1, "name": "Local", "kind": "local", "count": 1}]


def test_modified_updates(store):
    lp.create(store, "A")
    m = store.modified
    p0 = store.playlists[0]["modified"]
    lp.add_tracks(store, 0, [T("a")])
    assert store.modified >= m and store.playlists[0]["modified"] >= p0


def test_store_add_remove_tolerate_local_playlists(tmp_path):
    """Store.add/remove used to KeyError on playlists without a url (local ones)."""
    from pyusic.core import localplaylist as lp
    from pyusic.core.youtube import Store
    s = Store(config_dir=tmp_path / "c", cache_dir=tmp_path / "k") if "config_dir" in Store.__init__.__code__.co_varnames else Store(tmp_path / "c", tmp_path / "k")
    i = lp.create(s, "mine")
    j = s.add("remote", "https://youtu.be/x")
    assert s.add("remote2", "https://youtu.be/x") == j      # no KeyError on the local one
    s.remove(i)                                              # no KeyError, nothing to unlink
    assert [p["name"] for p in s.playlists] == ["remote2"]


# ---- covers ----

def _pl(tmp_path, n):
    from pyusic.core.youtube import Store, Track
    s = Store(tmp_path / "cfg", tmp_path / "cache")
    i = lp.create(s, "Mix")
    lp.add_tracks(s, i, [Track(id=f"t{k}", title=f"T{k}", channel="c", duration=10) for k in range(n)])
    return s, i


def test_cover_default_is_a_stable_collage(tmp_path):
    s, i = _pl(tmp_path, 8)
    c = lp.cover_of(s.playlists[i])
    assert c["kind"] == "tracks" and len(c["tracks"]) == 4 and len({t["id"] for t in c["tracks"]}) == 4
    assert lp.cover_of(s.playlists[i]) == c                       # stable between calls


def test_cover_few_tracks_empty_and_none(tmp_path):
    s, i = _pl(tmp_path, 3)
    assert [t["id"] for t in lp.cover_of(s.playlists[i])["tracks"]] == ["t0"]
    s2, j = _pl(tmp_path / "e", 0)
    assert lp.cover_of(s2.playlists[j])["kind"] == "none"
    lp.set_cover(s, i, "none")
    assert lp.cover_of(s.playlists[i])["kind"] == "none"


def test_cover_choices_and_validation(tmp_path):
    s, i = _pl(tmp_path, 8)
    lp.set_cover(s, i, "track", "t5")
    assert lp.cover_of(s.playlists[i])["tracks"] == [{"id": "t5", "topic": False}]
    lp.set_cover(s, i, "file", "abc.jpg")
    c = lp.cover_of(s.playlists[i])
    assert c["kind"] == "file" and c["file"] == "abc.jpg" and len(c["tracks"]) == 4          # tracks: fallback if the file is gone
    seeds = {lp.set_cover(s, i, "collage")["seed"] for _ in range(5)}
    assert len(seeds) > 1                                          # "shuffle" gives a new pick
    for bad in (("track", "nope"), ("file", "../x"), ("file", ""), ("zzz", "")):
        with pytest.raises(ValueError):
            lp.set_cover(s, i, *bad)
    with pytest.raises(ValueError):
        lp.set_cover(s, 5, "none")
    assert "cover" in Store_reload(s).playlists[i]


def Store_reload(s):
    from pyusic.core.youtube import Store
    return Store(s.config_dir, s.cache_dir)
