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
