"""The playback core, driven without any UI: this is how an Android front-end will use it."""
import asyncio
import json
from pathlib import Path

import pytest

import pyusic.core.session as sess
import pyusic.core.youtube as yt
from pyusic.core.session import Session

FIX = Path(__file__).parent / "fixtures"


class FakePlayer:
    def __init__(self, on_event, volume):
        self.on_event, self.plays, self.cmds = on_event, [], []

    async def play(self, url, ytdl_format=None, user_agent=None, start=0, title=None):
        self.plays.append((url, user_agent))

    async def cmd(self, *a):
        self.cmds.append(a)

    async def stop(self):
        pass

    async def set_normalize(self, on):
        pass

    def why(self, file_error=None):
        return "YouTube refused the stream (403)"


class Front(Session):
    def __init__(self, tmp_path):
        super().__init__(yt.Store(tmp_path / "cfg", tmp_path / "cache"), FakePlayer)
        self.said, self.spawned = [], []

    def say(self, message, severity="information", timeout=None):
        self.said.append(message)

    def spawn(self, coro, **kw):
        self.spawned.append(coro)
        coro.close()          # background work is not what these tests are about


def resolution(name):
    return yt.pick_streams(json.loads((FIX / name).read_text()))


def tracks(n=3):
    return [yt.Track(id=f"id{i}", title=f"t{i}", duration=100) for i in range(n)]


@pytest.fixture
def front(tmp_path, monkeypatch):
    async def fake_resolve(track):
        return resolution("formats_spc.json")
    monkeypatch.setattr(sess, "resolve", fake_resolve)
    return Front(tmp_path)


def run(coro):
    return asyncio.run(coro)


def test_spc_track_starts_in_hls_and_is_marked(front):
    ts = tracks()
    front.queue.load(ts, 0, False)
    run(front.play_track(ts[0]))
    assert front.current is ts[0] and front._hls_for == "id0"
    assert len(front.player.plays) == 1


def test_advance_walks_the_queue_and_stops_at_the_end(front):
    ts = tracks(2)
    front.queue.load(ts, 0, False)
    run(front.play_track(front.queue.select(0)))
    run(front.advance(1))
    assert front.current is ts[1]
    run(front.advance(1, auto=True))     # end of playlist, repeat off: playback stops
    assert front.current is None


def test_up_next_goes_first(front):
    ts = tracks(3)
    front.queue.load(ts, 0, False)
    front.enqueue(ts[2])
    run(front.play_track(front.queue.select(0)))
    run(front.advance(1))
    assert front.current is ts[2]
    assert front.said and "Up next" in front.said[0]


def test_dead_track_is_skipped(front):
    ts = tracks(3)
    front.store.mark_dead("id1", "video unavailable")
    front.queue.load(ts, 0, False)
    run(front.play_track(front.queue.select(0)))
    run(front.advance(1))
    assert front.current is ts[2]


def test_permanent_error_marks_dead_and_moves_on(front, monkeypatch):
    ts = tracks(2)
    front.queue.load(ts, 0, False)
    run(front.play_track(front.queue.select(0)))
    monkeypatch.setattr(front.player, "why", lambda e=None: "video unavailable")
    front._hls_for = "id0"            # already tried HLS
    front._player_event("end", "error", None)
    assert front.store.is_dead("id0")
    assert front.spawned              # advance was scheduled


def test_cycles_persist_settings(front):
    front.cycle_stream()
    assert front.stream == "opus" and front.store.settings["stream"] == "opus"
    front.cycle_repeat()
    assert front.repeat == "all"
    front.toggle_shuffle()
    assert front.shuffle is True


def test_prev_restarts_when_late_in_track(front):
    ts = tracks(2)
    front.queue.load(ts, 1, False)
    run(front.play_track(front.queue.select(1)))
    front.position = 30
    run(front.prev())
    assert ("seek", 0, "absolute") in front.player.cmds and front.current is ts[1]


# ---- listening statistics (front-ends set `stats`) ----

def test_stats_count_playing_time_only(front, tmp_path):
    from pyusic.core.stats import Stats
    front.stats = Stats(tmp_path / "stats")
    t0, t1 = tracks(2)
    asyncio.run(front.play_track(t0))
    for pos in (1, 2, 3, 4, 5):                       # the first position is only a baseline: 4 s of playback
        front._player_event("prop", "time-pos", float(pos))
    front._player_event("prop", "time-pos", 100.0)    # a seek: not listening
    front._player_event("prop", "time-pos", 101.0)
    front._player_event("prop", "pause", True)        # pause flushes: 4 s + 1 s
    front._player_event("prop", "time-pos", 102.0)    # while paused nothing counts
    front._player_event("prop", "time-pos", 103.0)
    assert front.stats.agg["total_ms"] == 5000
    front._player_event("prop", "pause", False)
    asyncio.run(front.play_track(t1))                 # a new track starts a new play
    front._player_event("prop", "time-pos", 1.0)
    front._player_event("prop", "time-pos", 2.0)
    front.stat_flush()
    s = front.stats.summary("all")
    assert s["ms"] == 6000 and {x["id"] for x in s["top_tracks"]} == {"id0", "id1"}
    evs = front.stats.export_events()
    assert len({e["play_id"] for e in evs}) == 2 and all(e["source"] == "tui" for e in evs)


def test_no_stats_is_harmless(front):
    asyncio.run(front.play_track(tracks(1)[0]))
    front._player_event("prop", "time-pos", 1.0)
    front._player_event("prop", "time-pos", 2.0)
    front.stat_flush()


def test_local_file_plays_directly_without_yt_dlp(front, monkeypatch):
    async def boom(track):
        raise AssertionError("a local file must not go through yt-dlp")
    monkeypatch.setattr(sess, "resolve", boom)
    front.stream = "hls"
    t = yt.Track(id="local:/music/a.mp3", title="a", duration=5)
    run(front.play_track(t))
    assert front.player.plays == [("/music/a.mp3", None)] and front._hls_for is None and front._direct_for is None
