"""UI tests for the Pyusic app: driven headless with Textual's pilot, fully offline.

The sandbox (files, mpv, visualizer, network) is set up by the `app_factory` fixture in conftest.py.
"""
from __future__ import annotations

import asyncio
import json
import time

import pytest
from textual.widgets import Input, OptionList

import pyusic.tui.app as appmod
import pyusic.core.session as sessmod
from pyusic.tui.app import Confirm, Help, Prompt, UpNext
from pyusic.core.history import History
from pyusic.core.youtube import Resolution, Store, Stream, Track

UA = "pyusic-test-agent"
SIZE = (120, 40)


# --------------------------------------------------------------------------- helpers


def tracks(prefix: str, n: int, duration: int = 100) -> list[Track]:
    return [Track(f"{prefix}{i}", f"{prefix} title {i}", "chan", duration) for i in range(n)]


def ids(items) -> list[str]:
    return [t.id for t in items]


def resolution(track_id: str, spc: bool = False, hls: bool = True) -> Resolution:
    """A pre-resolved track. `spc=True` gives an Opus URL YouTube refuses, so HLS is preferred (see Resolution.opus_refused)."""
    query = f"itag=251&id={track_id}" + ("&spc=test" if spc else "")
    return Resolution(
        opus=Stream(f"https://rr1.example/x?{query}", UA),
        hls=Stream(f"https://rr1.example/hls/{track_id}/index.m3u8", UA) if hls else None,
        at=time.time(),
    )


def stub_resolve(monkeypatch, answer=lambda t: resolution(t.id)) -> list[str]:
    """Replace the yt-dlp resolver; returns the list of track ids it was asked for."""
    calls: list[str] = []

    async def fake(track):
        calls.append(track.id)
        return answer(track)

    monkeypatch.setattr(sessmod, "resolve", fake)
    return calls


async def until(pilot, cond, timeout: float = 2.0) -> None:
    end = time.monotonic() + timeout
    while not cond():
        if time.monotonic() > end:
            raise AssertionError("timed out waiting for the app")
        await pilot.pause(0.02)


def seed_library(tr: list[Track], url: str = "https://x/list", resume: dict | None = None,
                 name: str = "Mix") -> str:
    """Write a saved playlist (with its cached track list) into the sandboxed library."""
    store = Store()
    store.add(name, url)
    store.save_cached(url, tr)
    if resume is not None:
        store.settings["resume"] = resume
    store.save()
    return url


def on_disk() -> dict:
    return json.loads(Store().file.read_text())


# --------------------------------------------------------------------------- up-next queue


def test_up_next_edit_and_advance(app_factory, monkeypatch):
    stub_resolve(monkeypatch, lambda t: None)       # plain player.play(track.url) path

    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            tr = tracks("q", 4)
            app.set_tracks("Q", tr)
            ol = app.query_one("#tracks", OptionList)
            ol.highlighted = 1
            await pilot.press("e")                   # q1 goes to the end of up-next
            ol.highlighted = 3
            await pilot.press("E")                   # q3 goes in front
            assert ids(app.queue.up_next) == ["q3", "q1"]

            await pilot.press("o")
            await until(pilot, lambda: isinstance(app.screen, UpNext))
            await pilot.press("J")                   # q3 moves down
            assert ids(app.queue.up_next) == ["q1", "q3"]
            await pilot.press("K")                   # and back up
            assert ids(app.queue.up_next) == ["q3", "q1"]
            await pilot.press("d")                   # remove the first one
            assert ids(app.queue.up_next) == ["q1"]
            await pilot.press("c")                   # clear
            assert app.queue.up_next == []
            await pilot.press("escape")
            await until(pilot, lambda: not isinstance(app.screen, UpNext))

            # advance plays up-next before the playlist, and does not move the playlist cursor
            app.queue.load(tr, 0, False)
            app.queue.enqueue(tr[3])
            await app.advance(1)
            assert app_factory.play_urls()[-1].endswith("v=q3")
            assert app.queue.pos == 0 and app.queue.up_next == []
            await app.advance(1)
            assert app_factory.play_urls()[-1].endswith("v=q1") and app.queue.pos == 1

            # repeat one replays the current track when it ends
            app.repeat = "one"
            await app.advance(1, auto=True)
            assert app_factory.play_urls()[-1].endswith("v=q1") and app.queue.current.id == "q1"

    asyncio.run(main())


# --------------------------------------------------------------------------- shuffle / repeat / stream keys


def test_shuffle_repeat_and_stream_keys(app_factory):
    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            app.queue.load(tracks("s", 3), 0, False)

            await pilot.press("s")
            assert app.shuffle is True and app.queue.order[0] == 0
            assert sorted(app.queue.order) == [0, 1, 2]
            await pilot.press("s")
            assert app.shuffle is False

            modes = []
            for _ in range(3):
                await pilot.press("r")
                modes.append(app.repeat)
            assert modes == ["all", "one", "off"]

            streams = []
            for _ in range(3):
                await pilot.press("Q")
                streams.append(app.stream)
            assert streams == ["opus", "hls", "auto"]

            await pilot.press("Q")
            assert app.stream == "opus"
            assert Store().settings["stream"] == "opus"      # persisted at once

    asyncio.run(main())


# --------------------------------------------------------------------------- play_track with pre-resolved streams


def test_auto_mode_plays_hls_when_opus_url_has_spc(app_factory, monkeypatch):
    calls = stub_resolve(monkeypatch, lambda t: resolution(t.id, spc=True))

    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            await app.play_queue(tracks("p", 3), 0)
            assert app_factory.play_urls()[-1] == "https://rr1.example/hls/p0/index.m3u8"
            assert app._hls_for == "p0" and app._direct_for == "p0"
            assert calls == ["p0"]

    asyncio.run(main())


def test_auto_mode_plays_opus_without_spc_and_modes_pick_their_stream(app_factory, monkeypatch):
    stub_resolve(monkeypatch, lambda t: resolution(t.id))

    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            await app.play_queue(tracks("p", 3), 0)
            assert app_factory.play_urls()[-1] == "https://rr1.example/x?itag=251&id=p0"
            assert app._hls_for is None

            app.stream = "hls"
            await app.play_track(tracks("p", 3)[1])
            assert app_factory.play_urls()[-1] == "https://rr1.example/hls/p1/index.m3u8"
            assert app._hls_for == "p1"

            app.stream = "opus"
            await app.play_track(tracks("p", 3)[2])
            assert app_factory.play_urls()[-1] == "https://rr1.example/x?itag=251&id=p2"

    asyncio.run(main())


def test_no_resolution_falls_back_to_the_track_url(app_factory, monkeypatch):
    stub_resolve(monkeypatch, lambda t: None)

    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            await app.play_queue(tracks("n", 2), 0)
            assert app_factory.plays[-1].url == "https://www.youtube.com/watch?v=n0"
            assert app_factory.plays[-1].ytdl_format is None

            app.stream = "hls"
            await app.play_track(tracks("n", 2)[1])
            assert app_factory.plays[-1].url == "https://www.youtube.com/watch?v=n1"
            assert app_factory.plays[-1].ytdl_format == appmod.HLS_FORMAT
            await pilot.pause(0.05)

    asyncio.run(main())


def test_refused_opus_switches_to_cached_hls_without_resolving_again(app_factory, monkeypatch):
    calls = stub_resolve(monkeypatch, lambda t: resolution(t.id))

    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            await app.play_queue(tracks("p", 2), 0)
            assert app_factory.play_urls()[-1].startswith("https://rr1.example/x?")
            assert calls == ["p0"]

            app._player_event("end", "error", "x")          # mpv reports the Opus URL as refused
            await until(pilot, lambda: len(app_factory.plays) == 2)
            assert app_factory.play_urls()[-1] == "https://rr1.example/hls/p0/index.m3u8"
            assert app._hls_for == "p0"
            assert calls == ["p0"]                           # no second yt-dlp call

    asyncio.run(main())


def test_changing_track_during_a_slow_resolve_plays_only_the_new_track(app_factory, monkeypatch):
    async def main():
        gate = asyncio.Event()

        async def fake(track):
            if track.id == "slow":
                await gate.wait()
            return resolution(track.id)

        monkeypatch.setattr(sessmod, "resolve", fake)
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            slow, fast = Track("slow", "Slow"), Track("fast", "Fast")
            pending = asyncio.create_task(app.play_track(slow))
            await pilot.pause(0.05)
            await app.play_track(fast)               # the user moves on while slow is still resolving
            gate.set()
            await pending
            assert app.current is fast
            assert [u for u in app_factory.play_urls() if "slow" in u or "/slow" in u] == []
            assert app_factory.play_urls()[-1].endswith("id=fast")
            assert len(app_factory.plays) == 1

    asyncio.run(main())


# --------------------------------------------------------------------------- prefetch


def test_prefetch_resolves_next_track_once(app_factory, monkeypatch):
    calls = stub_resolve(monkeypatch, lambda t: resolution(t.id))

    class NoWait:
        """pyusic.tui.app's view of asyncio: the 3 s wait before a prefetch becomes instant. Only this module sees it."""
        def __getattr__(self, name):
            return getattr(asyncio, name)

        async def sleep(self, delay, *a, **kw):
            await asyncio.sleep(0)

    monkeypatch.setattr(sessmod, "asyncio", NoWait())

    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            queue = tracks("f", 3)
            await app.play_queue(queue, 0)
            # the background prefetch that play_track starts has already run; start from a clean slate
            await until(pilot, lambda: app.resolved.get("f1") is not None)
            app.resolved.drop("f1")
            calls.clear()

            await app.prefetch_next()
            assert calls == ["f1"]
            assert app.resolved.get("f1") is not None and app.resolved.get("f2") is None

            await app.advance(1)                     # plays from the cache: no new resolution
            assert calls == ["f1"]
            assert app_factory.play_urls()[-1].endswith("id=f1")
            await pilot.pause(0.05)

    asyncio.run(main())


# --------------------------------------------------------------------------- resume


def test_saved_position_is_resumed_by_space(app_factory, monkeypatch):
    stub_resolve(monkeypatch, lambda t: None)
    seed_library(tracks("r", 5), resume={"url": "https://x/list", "track": "r3", "pos": 77})

    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            tr = app.query_one("#tracks", OptionList)
            await until(pilot, lambda: tr.highlighted == 3)
            await pilot.press("space")
            await until(pilot, lambda: len(app_factory.plays) == 1)
            assert app_factory.plays[0].url.endswith("v=r3")
            assert app_factory.plays[0].start == 77
            assert app.current.id == "r3"
            await pilot.pause(0.05)

    asyncio.run(main())


def test_no_resume_ignores_and_forgets_the_saved_position(app_factory):
    seed_library(tracks("r", 5), resume={"url": "https://x/list", "track": "r3", "pos": 77})

    app = app_factory.make(resume=False)
    assert app.resume is None
    assert "resume" not in app.store.settings
    assert "resume" not in on_disk()["settings"]


# --------------------------------------------------------------------------- sleep timer


def test_sleep_timer_fades_pauses_restores_volume_and_z_cycles(app_factory):
    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            clock = [0.0]
            app.sleep.clock = lambda: clock[0]
            app.current = Track("a", "T")
            app.paused = False
            app.volume = 70.0

            await app.remote_command(["sleep", "1"])
            assert app.sleep.active and app.sleep.minutes_left() == 1

            clock[0] = 55                            # last 10 s: fade out
            await app.sleep_tick()
            assert app_factory.volume_cmds()[-1] == pytest.approx(35.0)

            clock[0] = 61                            # expired: pause, volume back to where it was
            await app.sleep_tick()
            assert ("set_property", "pause", True) in app_factory.cmds
            assert app_factory.volume_cmds()[-1] == 70.0
            assert not app.sleep.active

            await pilot.press("z")                   # off -> 15 min
            assert app.sleep.active and app.sleep.minutes_left() == 15
            await pilot.press("z", "z", "z")         # 30 -> 60 -> off
            assert not app.sleep.active

    asyncio.run(main())


# --------------------------------------------------------------------------- favorites


def test_favorites_toggle_sidebar_and_store(app_factory):
    seed_library(tracks("f", 4))

    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            tr = app.query_one("#tracks", OptionList)
            await until(pilot, lambda: len(app.view) == 4)
            tr.focus()
            tr.highlighted = 2
            await pilot.press("f")
            await until(pilot, lambda: "fav" in app.sidebar_ids)
            assert ids(Store().favorites) == ["f2"]

            app.open_entry("fav")
            assert ids(app.view) == ["f2"]
            tr.focus()
            tr.highlighted = 0
            await pilot.press("f")                   # unfavorite the only one
            await until(pilot, lambda: "fav" not in app.sidebar_ids)
            assert Store().favorites == [] and app.store.favorites == []

    asyncio.run(main())


# --------------------------------------------------------------------------- dead tracks


def test_dead_tracks_are_skipped_on_advance_and_drawn_struck_out(app_factory, monkeypatch):
    stub_resolve(monkeypatch, lambda t: None)

    async def main():
        app = app_factory.make()
        app.stream = "opus"
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            app.store.mark_dead("a1", "video unavailable")
            app.store.mark_dead("a2", "video unavailable")
            await app.play_queue(tracks("a", 5), 0)
            await app.advance(1)
            assert app.current.id == "a3"
            assert app_factory.play_urls()[-1].endswith("v=a3")

            app.all_tracks = tracks("a", 5)
            app.apply_filter()
            i = next(i for i, t in enumerate(app.view) if t.id == "a1")
            cells = [c._cells[0] for c in app.row(i).columns]
            assert cells[0].plain == "✗"

    asyncio.run(main())


def test_permanent_error_marks_dead_and_moves_on(app_factory, monkeypatch):
    stub_resolve(monkeypatch, lambda t: None)

    async def main():
        app = app_factory.make()
        app.stream = "opus"
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            await app.play_queue(tracks("b", 5), 2)
            monkeypatch.setattr(app.player, "why", lambda file_error=None: "video unavailable")
            app._player_event("end", "error", "x")
            await until(pilot, lambda: app.current is not None and app.current.id == "b3")
            assert app.store.is_dead("b2") and app.store.dead["b2"] == "video unavailable"
            assert app.errors_in_a_row == 0
            await pilot.pause(0.05)

    asyncio.run(main())


def test_three_permanent_failures_in_a_row_do_not_stop_playback(app_factory, monkeypatch):
    stub_resolve(monkeypatch, lambda t: None)

    async def main():
        app = app_factory.make()
        app.stream = "opus"
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            await app.play_queue(tracks("c", 4), 0)
            monkeypatch.setattr(app.player, "why", lambda file_error=None: "age-restricted")
            for n in range(3):
                app._player_event("end", "error", "x")
                await until(pilot, lambda: app.current is not None and app.current.id == f"c{n + 1}")
            assert app.current.id == "c3" and app.errors_in_a_row == 0

    asyncio.run(main())


def test_three_transient_failures_stop_playback(app_factory, monkeypatch):
    stub_resolve(monkeypatch, lambda t: None)

    async def main():
        app = app_factory.make()
        app.stream = "opus"
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            await app.play_queue(tracks("d", 5), 0)
            monkeypatch.setattr(app.player, "why", lambda file_error=None: "network problem")
            app._player_event("end", "error", "x")
            await until(pilot, lambda: app.current is not None and app.current.id == "d1")
            assert app.errors_in_a_row == 1
            app._player_event("end", "error", "x")
            await until(pilot, lambda: app.current is not None and app.current.id == "d2")
            assert app.errors_in_a_row == 2
            app._player_event("end", "error", "x")
            await until(pilot, lambda: app.current is None)
            assert app.errors_in_a_row == 0
            assert app_factory.stops == 1
            assert app.store.dead == {}              # transient: nothing is remembered as dead
            await pilot.pause(0.05)

    asyncio.run(main())


def test_dead_track_that_plays_again_is_revived(app_factory, monkeypatch):
    stub_resolve(monkeypatch, lambda t: None)

    async def main():
        app = app_factory.make()
        app.stream = "opus"
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            app.store.mark_dead("zz", "video unavailable")       # unrelated: must stay dead
            await app.play_queue(tracks("e", 3), 0)
            app.store.mark_dead("e0", "private, or needs a login")
            app._player_event("prop", "time-pos", 1.0)          # it plays after all
            assert not app.store.is_dead("e0")
            assert app.store.is_dead("zz")
            assert not Store().is_dead("e0") and Store().is_dead("zz")

    asyncio.run(main())


def test_repeat_one_moves_past_a_dead_track(app_factory, monkeypatch):
    stub_resolve(monkeypatch, lambda t: None)

    async def main():
        app = app_factory.make()
        app.stream = "opus"
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            app.repeat = "one"
            await app.play_queue(tracks("r", 3), 0)
            monkeypatch.setattr(app.player, "why", lambda file_error=None: "video unavailable")
            app._player_event("end", "error", "x")
            await until(pilot, lambda: app.current is not None and app.current.id == "r1")
            assert app.store.is_dead("r0")

    asyncio.run(main())


# --------------------------------------------------------------------------- radio


def _radio_stub(monkeypatch, seed: Track) -> None:
    async def radio(track_id, n=50):
        return [seed] + tracks("rad", 4)

    monkeypatch.setattr(appmod, "radio", radio)


def test_radio_while_playing_queues_after_the_seed_without_interrupting(app_factory, monkeypatch):
    stub_resolve(monkeypatch, lambda t: None)
    seed = Track("seed", "Seed song", "chan", 200)
    _radio_stub(monkeypatch, seed)

    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            app.queue.load([seed], 0, False)
            await app.play_track(seed)
            played = len(app_factory.plays)

            await pilot.press("R")
            await until(pilot, lambda: len(app.queue.tracks) == 5)
            assert len(app_factory.plays) == played          # nothing restarted
            assert app.current.id == "seed"
            assert app.queue.pos == 0
            assert app.queue.tracks[app.queue.order[1]].id == "rad0"

    asyncio.run(main())


def test_radio_when_idle_starts_the_highlighted_track(app_factory, monkeypatch):
    stub_resolve(monkeypatch, lambda t: None)
    seed = Track("seed", "Seed song", "chan", 200)
    _radio_stub(monkeypatch, seed)

    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            app.set_tracks("Seeds", [seed])          # nothing playing, first row highlighted
            await pilot.press("R")
            await until(pilot, lambda: len(app_factory.plays) == 1)
            assert app_factory.plays[0].url == seed.url
            assert app.queue.pos == 0 and len(app.queue.tracks) == 5

    asyncio.run(main())


def test_radio_with_nothing_to_seed_only_notifies(app_factory, monkeypatch):
    stub_resolve(monkeypatch, lambda t: None)       # radio itself is the network stub: it must not be called

    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            app.set_tracks("", [])
            notes: list[str] = []
            monkeypatch.setattr(app, "notify", lambda message, **kw: notes.append(str(message)))
            await pilot.press("R")
            await pilot.pause(0.05)
            assert any("Play or highlight a track first" in n for n in notes)
            assert app.current is None and app_factory.plays == []

    asyncio.run(main())


# --------------------------------------------------------------------------- search history


def test_search_prompt_steps_through_history(app_factory):
    store = Store()
    store.settings["search_history"] = ["b", "a"]
    store.save()

    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            await pilot.press("g")
            await until(pilot, lambda: isinstance(app.screen, Prompt))
            seq = []
            for key in ("up", "up", "down", "down"):
                await pilot.press(key)
                await pilot.pause(0.02)
                seq.append(app.screen.query_one(Input).value)
            assert seq == ["b", "a", "b", ""]        # past the newest entry: back to what was typed (nothing)

    asyncio.run(main())


# --------------------------------------------------------------------------- dialogs


def _inside(region, screen) -> bool:
    return region.x >= 0 and region.y >= 0 and region.right <= screen.width and region.bottom <= screen.height


@pytest.mark.parametrize("size", [(120, 40), (100, 24), (80, 20)])
def test_help_dialog_fits_and_closes_with_escape(app_factory, size):
    async def main():
        app = app_factory.make()
        async with app.run_test(size=size) as pilot:
            await pilot.pause(0.05)
            await pilot.press("question_mark")
            await until(pilot, lambda: isinstance(app.screen, Help))
            screen = app.screen.region
            dlg = app.screen.query_one("#help-dialog").region
            hint = app.screen.query_one("#dlg-hint").region
            assert _inside(dlg, screen), (dlg, screen)
            assert _inside(hint, screen) and hint.height > 0

            body = app.screen.query_one("#help-body")
            if size == (80, 20):                     # too small for all the text: it must scroll
                assert body.virtual_size.height > body.size.height
                before = body.scroll_y
                await pilot.press("down", "pagedown")
                await pilot.pause(0.02)
                assert body.scroll_y > before

            await pilot.press("escape")
            await until(pilot, lambda: not isinstance(app.screen, Help))

    asyncio.run(main())


def test_other_dialogs_keep_their_width(app_factory):
    async def main():
        app = app_factory.make()
        async with app.run_test(size=SIZE) as pilot:
            await pilot.pause(0.05)
            app.push_screen(Confirm("Remove?"))
            await until(pilot, lambda: isinstance(app.screen, Confirm))
            await until(pilot, lambda: bool(app.screen.query("#dialog")))
            assert app.screen.query_one("#dialog").region.width == 64

    asyncio.run(main())
