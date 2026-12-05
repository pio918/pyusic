import asyncio
import json
import random

from pyusic.core import discover as dc
from pyusic.core.youtube import Store, Track, YtError


def T(i, **kw):
    return Track(i, kw.pop("title", f"Title {i}"), **kw)


def run(coro):
    return asyncio.run(coro)


class FakeRadio:
    """radio_fn stand-in: per-seed canned lists, or a YtError."""
    def __init__(self, data=None, fail=False):
        self.data, self.fail, self.calls = data or {}, fail, []

    async def __call__(self, seed, n=50):
        self.calls.append(seed)
        if self.fail:
            raise YtError("offline")
        return list(self.data.get(seed, []))


def store(tmp_path, favs=(), recent=(), playlists=None):
    s = Store(tmp_path / "cfg", tmp_path / "cache")
    s.favorites = [T(i) for i in favs]
    for i in recent:
        dc.push_recent(s, T(i))
    s.playlists = playlists or []
    return s


def ids(tracks):
    return [t.id for t in tracks]


def test_dedup_and_filters(tmp_path):
    s = store(tmp_path, favs=["f1"], recent=["r1"],
              playlists=[{"name": "loc", "tracks": [{"id": "inlocal", "title": "x"}]},
                         {"name": "rem", "url": "https://x/pl"}])
    s.save_cached("https://x/pl", [T("inremote")])
    s.mark_dead("dead1", "video unavailable")
    cand = [T("f1"), T("r1"), T("inlocal"), T("inremote"), T("dead1"), T("local:/a.mp3"),
            T("new1"), T("new1"), T("new2")]
    radio = FakeRadio({"f1": cand, "r1": cand})
    out = run(dc.discover(s, rng=random.Random(1), radio_fn=radio))
    assert sorted(ids(out)) == ["new1", "new2"]


def test_now_playing_is_seed_and_excluded(tmp_path):
    s = store(tmp_path, favs=["f1"])
    radio = FakeRadio({"np": [T("np"), T("a")], "f1": [T("b")]})
    out = run(dc.discover(s, rng=random.Random(0), radio_fn=radio, now_playing_id="np"))
    assert radio.calls[0] == "np" and "np" not in ids(out)
    assert sorted(ids(out)) == ["a", "b"]


def test_no_favorites_uses_history_only(tmp_path):
    s = store(tmp_path, recent=["r1", "r2"])
    radio = FakeRadio({"r1": [T("a")], "r2": [T("b")]})
    res = run(dc.discover_ex(s, rng=random.Random(0), radio_fn=radio))
    assert sorted(ids(res.tracks)) == ["a", "b"] and res.reason == ""
    assert sorted(radio.calls) == ["r1", "r2"]


def test_no_seeds(tmp_path):
    s = store(tmp_path)
    radio = FakeRadio()
    res = run(dc.discover_ex(s, radio_fn=radio))
    assert res.tracks == [] and res.reason == dc.NO_SEEDS and radio.calls == []
    assert run(dc.discover(s, radio_fn=radio)) == []


def test_seed_count_is_limited_and_mixes_sources(tmp_path):
    s = store(tmp_path, favs=["f1", "f2", "f3"], recent=["r1", "r2", "r3"])
    seeds = dc.pick_seeds(s, random.Random(3))
    assert len(seeds) == dc.SEEDS and len(set(seeds)) == dc.SEEDS
    assert any(x.startswith("r") for x in seeds) and any(x.startswith("f") for x in seeds)


def test_interleaves_seeds(tmp_path):
    s = store(tmp_path, favs=["f1"], recent=["r1"])
    radio = FakeRadio({"f1": [T(f"a{i}") for i in range(4)], "r1": [T(f"b{i}") for i in range(4)]})
    out = run(dc.discover(s, rng=random.Random(5), radio_fn=radio))
    kinds = [t.id[0] for t in out]
    assert len(kinds) == 8
    assert all(kinds[i] != kinds[i + 1] for i in range(len(kinds) - 1))


def test_network_error_without_cache(tmp_path):
    s = store(tmp_path, favs=["f1"])
    res = run(dc.discover_ex(s, radio_fn=FakeRadio(fail=True)))
    assert res.tracks == [] and res.reason == dc.NETWORK


def test_network_error_with_cache(tmp_path):
    s = store(tmp_path, favs=["f1"])
    clock = [1000.0]
    run(dc.discover(s, radio_fn=FakeRadio({"f1": [T("a"), T("b")]}), clock=lambda: clock[0]))
    clock[0] += 100 * 3600                       # long expired
    res = run(dc.discover_ex(s, radio_fn=FakeRadio(fail=True), clock=lambda: clock[0]))
    assert sorted(ids(res.tracks)) == ["a", "b"] and res.from_cache and res.reason == dc.FROM_CACHE


def test_partial_network_failure_still_works(tmp_path):
    s = store(tmp_path, favs=["f1"], recent=["r1"])

    async def flaky(seed, n=50):
        if seed == "r1":
            raise YtError("x")
        return [T("a")]
    res = run(dc.discover_ex(s, rng=random.Random(0), radio_fn=flaky))
    assert ids(res.tracks) == ["a"] and res.reason == ""


def test_fresh_cache_skips_network_and_refresh_bypasses(tmp_path):
    s = store(tmp_path, favs=["f1"])
    clock = [1000.0]
    radio = FakeRadio({"f1": [T("a")]})
    run(dc.discover(s, radio_fn=radio, clock=lambda: clock[0]))
    clock[0] += 3600
    run(dc.discover(s, radio_fn=radio, clock=lambda: clock[0]))
    assert len(radio.calls) == 1                 # served from cache
    run(dc.discover(s, radio_fn=radio, clock=lambda: clock[0], refresh=True))
    assert len(radio.calls) == 2


def test_expired_cache_refetches(tmp_path):
    s = store(tmp_path, favs=["f1"])
    clock = [1000.0]
    radio = FakeRadio({"f1": [T("a")]})
    run(dc.discover(s, radio_fn=radio, clock=lambda: clock[0]))
    clock[0] += 7 * 3600
    run(dc.discover(s, radio_fn=radio, clock=lambda: clock[0]))
    assert len(radio.calls) == 2
    clock[0] += 3600
    run(dc.discover(s, radio_fn=radio, clock=lambda: clock[0], ttl_hours=0.5))
    assert len(radio.calls) == 3                 # configurable expiry


def test_cache_is_refiltered_against_library(tmp_path):
    s = store(tmp_path, favs=["f1"])
    radio = FakeRadio({"f1": [T("a"), T("b")]})
    run(dc.discover(s, radio_fn=radio))
    s.mark_dead("a", "private, or needs a login")
    out = run(dc.discover(s, radio_fn=radio))
    assert ids(out) == ["b"] and len(radio.calls) == 1


def test_corrupt_cache_is_ignored(tmp_path):
    s = store(tmp_path, favs=["f1"])
    (s.cache_dir / dc.CACHE_FILE).write_text("{not json")
    out = run(dc.discover(s, radio_fn=FakeRadio({"f1": [T("a")]})))
    assert ids(out) == ["a"]
    assert json.loads((s.cache_dir / dc.CACHE_FILE).read_text())["tracks"][0]["id"] == "a"


def test_everything_known(tmp_path):
    s = store(tmp_path, favs=["f1"])
    res = run(dc.discover_ex(s, radio_fn=FakeRadio({"f1": [T("f1")]})))
    assert res.tracks == [] and res.reason == dc.ALL_KNOWN


def test_deterministic_with_rng_and_n(tmp_path):
    s = store(tmp_path, favs=["f1", "f2", "f3"], recent=["r1", "r2", "r3"])
    data = {k: [T(f"{k}-{i}") for i in range(10)] for k in ["f1", "f2", "f3", "r1", "r2", "r3"]}
    a = run(dc.discover(s, n=8, rng=random.Random(42), radio_fn=FakeRadio(data), refresh=True))
    b = run(dc.discover(s, n=8, rng=random.Random(42), radio_fn=FakeRadio(data), refresh=True))
    assert ids(a) == ids(b) and len(a) == 8


def test_push_recent(tmp_path):
    s = store(tmp_path)
    for i in ["a", "b", "a"]:
        dc.push_recent(s, T(i))
    dc.push_recent(s, T("local:/x.mp3"))
    assert [t["id"] for t in s.settings[dc.RECENT_KEY]] == ["a", "b"]
