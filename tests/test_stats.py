"""Listening statistics (core/stats.py): pure, offline, with a fake clock."""
import json
import time
from datetime import datetime

import pytest

import pyusic.core.api as api
from pyusic.core.stats import Stats, artist_of


def ts(y, m, d, h=12):
    return datetime(y, m, d, h).timestamp()


class Clock:
    def __init__(self, t):
        self.t = t

    def __call__(self):
        return self.t


def T(i, ch="Band", dur=200, **kw):
    return {"id": i, "title": f"t{i}", "channel": ch, "duration": dur, **kw}


@pytest.fixture
def clock():
    return Clock(ts(2026, 12, 9))          # a Wednesday


@pytest.fixture
def st(tmp_path, clock):
    return Stats(tmp_path / "stats", clock)


def test_artist_of():
    assert artist_of("Oasis - Topic") == "Oasis" and artist_of("AdeleVEVO") == "Adele" and artist_of("") == "?"
    assert artist_of("Plain") == "Plain" and artist_of(" - Topic") == "- Topic"


def test_play_counts_after_30s_or_half_of_a_short_track(st):
    assert st.record(T("a"), 20_000, "p1") and st.agg["total_plays"] == 0
    st.record(T("a"), 15_000, "p1")                            # 35 s cumulative -> counted once
    st.record(T("a"), 60_000, "p1")
    assert st.agg["total_plays"] == 1 and st.agg["total_ms"] == 95_000
    st.record(T("s", dur=20), 9_000, "p2")                     # 20 s track: half = 10 s
    assert st.agg["total_plays"] == 1
    st.record(T("s", dur=20), 1_500, "p2")
    assert st.agg["total_plays"] == 2


def test_rejects_bad_input(st):
    with pytest.raises(ValueError):
        st.record({"title": "x"}, 1000, "p")
    assert st.record(T("a"), 0, "p") is False and st.record(T("a"), -5, "p") is False
    assert st.record(T("a"), 10**9, "p") is False and st.record(T("a"), 1000, "") is False
    assert st.agg["total_ms"] == 0


def test_periods_and_top(tmp_path, clock):
    st = Stats(tmp_path / "s", clock)
    for t, i, ch, ms, pid in [(ts(2026, 12, 9), "a", "Oasis - Topic", 240_000, "1"), (ts(2026, 12, 9), "b", "Kings", 60_000, "2"),
                              (ts(2026, 12, 7), "a", "Oasis - Topic", 240_000, "3"),     # Monday of the same week
                              (ts(2026, 12, 6), "c", "Kings", 300_000, "4"),             # Sunday: previous week, same month
                              (ts(2026, 3, 1), "c", "Kings", 300_000, "5")]:             # same year
        clock.t = t
        st.record(T(i, ch), ms, pid)
    clock.t = ts(2026, 12, 9, 20)
    assert st.summary("today")["ms"] == 300_000 and st.summary("today")["plays"] == 2
    assert st.summary("week")["ms"] == 540_000
    assert st.summary("month")["ms"] == 840_000
    assert st.summary("year")["ms"] == 1_140_000 and st.summary("all")["ms"] == 1_140_000
    top = st.summary("week")["top_artists"]
    assert [x["name"] for x in top] == ["Oasis", "Kings"] and top[0]["ms"] == 480_000
    tt = st.summary("all")["top_tracks"]
    assert [x["id"] for x in tt] == ["c", "a", "b"]          # c and a: 2 plays each, c has more minutes
    assert tt[0]["plays"] == 2 and tt[0]["title"] == "tc" and tt[0]["artist"] == "Kings"
    with pytest.raises(ValueError):
        st.summary("decade")
    assert st.summary("all")["genres"] is None


def test_series_streak_and_best_hour(tmp_path, clock):
    st = Stats(tmp_path / "s", clock)
    for d in (7, 8, 9):
        clock.t = ts(2026, 12, d, 21)
        st.record(T("a"), 100_000, f"p{d}")
    s = st.summary("week")
    assert s["streak"] == 3 and s["best_hour"] == 21
    assert len(s["series"]) == 14 and s["series"][-1] == {"day": "2026-12-09", "ms": 100_000}
    assert s["series"][0]["ms"] == 0
    clock.t = ts(2026, 12, 11)                                 # two days with nothing: streak broken
    assert st.summary("week")["streak"] == 0
    clock.t = ts(2026, 12, 10)                                 # today empty, yesterday not over: still 3
    assert st.summary("week")["streak"] == 3


def test_persistence_and_replay_after_crash(tmp_path, clock):
    f = tmp_path / "s"
    st = Stats(f, clock)
    st.record(T("a"), 40_000, "p1")                            # counted -> flushed
    st.record(T("a"), 10_000, "p1")                            # not flushed yet (dirty)
    assert json.loads((f / "stats.json").read_text())["total_ms"] == 40_000
    again = Stats(f, clock)                                    # replays the unflushed tail from the log
    assert again.agg["total_ms"] == 50_000 and again.agg["total_plays"] == 1
    again.record(T("b"), 5_000, "p2")
    again.flush()
    assert Stats(f, clock).agg["total_ms"] == 55_000


def test_torn_last_line_is_dropped_and_log_stays_usable(tmp_path, clock):
    f = tmp_path / "s"
    st = Stats(f, clock)
    st.record(T("a"), 40_000, "p1")
    with open(f / "events.jsonl", "ab") as fh:
        fh.write(b'{"ts": 1, "da')                              # crash in the middle of a write
    s2 = Stats(f, clock)
    assert s2.agg["total_ms"] == 40_000
    s2.record(T("b"), 31_000, "p2")
    s3 = Stats(f, clock)
    assert s3.agg["total_ms"] == 71_000 and s3.agg["total_plays"] == 2


def test_aggregates_rebuild_from_the_log(tmp_path, clock):
    f = tmp_path / "s"
    st = Stats(f, clock)
    for i in range(5):
        st.record(T(f"v{i}"), 31_000, f"p{i}")
    want = st.summary("all")
    (f / "stats.json").unlink()
    assert Stats(f, clock).summary("all") == want


def test_log_replaced_or_truncated_restarts(tmp_path, clock):
    f = tmp_path / "s"
    st = Stats(f, clock)
    st.record(T("a"), 40_000, "p1")
    (f / "events.jsonl").write_text("")                          # offset now beyond the log
    assert Stats(f, clock).agg["total_ms"] == 0


def test_clear(st):
    st.record(T("a"), 40_000, "p1")
    st.clear()
    assert st.agg["total_ms"] == 0 and not st.events.exists() and not st.file.exists()
    st.record(T("a"), 1_000, "p9")
    assert st.agg["total_ms"] == 1_000


def test_facade(tmp_path, monkeypatch):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "files" / "config"), str(tmp_path / "cache"))
    r = json.loads(api.stats_record(json.dumps(T("a", "X - Topic")), 45_000, "pp"))
    assert r["ok"] and r["stored"] is True
    s = json.loads(api.stats_summary("all"))
    assert s["ok"] and s["plays"] == 1 and s["top_artists"][0]["name"] == "X" and s["genres"] is None
    assert json.loads(api.stats_summary("nope"))["ok"] is False
    assert json.loads(api.stats_record("{}", 1, "p"))["ok"] is False
    api.stats_flush()
    assert (tmp_path / "files" / "config" / "stats" / "stats.json").exists()
    assert json.loads(api.stats_clear())["ok"] and json.loads(api.stats_summary("all"))["plays"] == 0


def test_artist_of_the_month(tmp_path, clock):
    st = Stats(tmp_path / "s", clock)
    assert st.summary("all")["artist_month"] is None
    clock.t = ts(2026, 11, 30)
    st.record(T("o", "Old"), 500_000, "p0")                     # last month: ignored
    clock.t = ts(2026, 12, 2)
    st.record(T("a", "Ann"), 60_000, "p1")
    st.record(T("b", "Bob"), 90_000, "p2")
    clock.t = ts(2026, 12, 9)
    assert st.summary("today")["artist_month"] == {"name": "Bob", "ms": 90_000}


NCS = "Janji - Heroes Tonight (feat. Johnning) | Progressive House | NCS - Copyright Free Music"


def test_title_parts_and_label_channels():
    from pyusic.core.stats import title_parts
    assert title_parts(NCS) == ("Janji", "Progressive House")
    assert title_parts("Diviners feat. Contacreast - Tropic Love | Tropical House | NCS - Copyright Free Music") == ("Diviners", "Tropical House")
    assert title_parts("Jim Yosef & Anna Yvette - Linked | House | NCS - Copyright Free Music") == ("Jim Yosef", "House")
    assert title_parts("Axol x Alex Skrindo - You | Electro House | NCS - Copyright Free Music")[0] == "Axol"
    assert title_parts("Just a title") == ("", None)
    assert artist_of("NoCopyrightSounds", title=NCS) == "Janji"
    assert artist_of("NoCopyrightSounds", title="no dash here") == "NoCopyrightSounds"      # nothing to go on: keep the label
    assert artist_of("Walking On Rivers OFFICIAL") == "Walking On Rivers"
    assert artist_of("Some Band", title="Other - Song") == "Other"                           # a re-upload: the title names the artist
    assert artist_of("Some Band", title="Some Band - Song") == "Some Band"


def test_label_plays_count_for_the_artist_and_carry_a_genre(st):
    st.record({"id": "n1", "title": NCS, "channel": "NoCopyrightSounds", "duration": 200}, 60_000, "p")
    s = st.summary("all")
    assert s["top_artists"][0]["name"] == "Janji" and st.tag_genre("Janji") == "Progressive House"
    assert st.tag_genre("Nobody") is None


def test_old_aggregates_are_rebuilt_with_the_new_rules(tmp_path, clock):
    st = Stats(tmp_path / "s", clock)
    st.record(T("x", "Band"), 60_000, "p0")
    # an event written by an older version: the label's name as artist, aggregates with version 1
    ev = {"ts": clock.t, "day": "2026-12-09", "hour": 12, "id": "n1", "title": NCS, "artist": "NoCopyrightSounds",
          "duration": 200, "ms": 60_000, "play_id": "old", "counted": True}
    with open(st.events, "a") as f:
        f.write(json.dumps(ev) + "\n")
    st.flush()
    agg = json.loads(st.file.read_text())
    agg["version"] = 1
    st.file.write_text(json.dumps(agg))
    again = Stats(tmp_path / "s", clock)
    assert {a["name"] for a in again.summary("all")["top_artists"]} == {"Band", "Janji"}
    assert again.tag_genre("Janji") == "Progressive House" and again.agg["total_ms"] == 120_000


def test_reposts_are_credited_to_the_artist_in_the_title():
    assert artist_of("Rizvscreation", title="Linkin Park - Crawling (Lyrics)") == "Linkin Park"
    assert artist_of("YOUMUSIC", title="Linkin Park – Crawling (Audio)") == "Linkin Park"          # en dash
    assert artist_of("Linkin Park", title="Crawling [Official HD Music Video] - Linkin Park") == "Linkin Park"
    assert artist_of("Queen Official", title="Queen – Bohemian Rhapsody") == "Queen"
    assert artist_of("Oasis - Topic", True, "Wonderwall - Remastered") == "Oasis"                  # official audio is trusted
    assert artist_of("Some Channel", title="Just a title") == "Some Channel"
    assert artist_of("", title="Saybia - In Spite Of (Live)") == "Saybia" and artist_of("") == "?"


def test_unknown_artist_is_never_listed(st, clock):
    st.record({"id": "u", "title": "no way to know", "channel": "", "duration": 200}, 60_000, "p1")
    st.record(T("a", "Band"), 40_000, "p2")
    s = st.summary("all")
    assert [x["name"] for x in s["top_artists"]] == ["Band"] and s["artist_month"]["name"] == "Band"
    assert next(t for t in s["top_tracks"] if t["id"] == "u")["artist"] == ""                      # shown as nothing, not "?"


def test_remove_a_track_or_an_artist_rebuilds_the_totals(tmp_path):
    s = Stats(tmp_path, clock=lambda: 1_800_000_000)
    for i, (tid, ch) in enumerate((("a", "Band"), ("b", "Oops"), ("b", "Oops"), ("c", "Band"))):
        assert s.record({"id": tid, "title": f"{ch} - song {tid}", "channel": ch, "duration": 200}, 40_000, f"p{i}")
    s.flush()
    assert s.remove("track", "b") == 2
    assert s.summary("all")["total_plays"] == 2 and [t["id"] for t in s.summary("all")["top_tracks"]] == ["a", "c"]
    assert Stats(tmp_path, clock=lambda: 1_800_000_000).summary("all")["total_plays"] == 2     # survives a reload
    assert s.remove("artist", "Band") == 2
    assert s.summary("all")["total_plays"] == 0 and s.summary("all")["top_artists"] == []
    assert s.remove("track", "zzz") == 0
    assert list(tmp_path.glob("events.before-remove-*.jsonl"))
    with pytest.raises(ValueError):
        s.remove("album", "x")
