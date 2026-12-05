"""Playback engine: queue, stream choice and fallback, prefetch, dead tracks, mpv events.

No UI and no OS knowledge. A front-end (the Textual TUI, an Android bridge) overrides the `ui_*` hooks, `say` and
`spawn`, and gives a `make_player(on_event, volume)` factory. The Player itself is a port (see player.py)."""
from __future__ import annotations

import asyncio
import uuid
from pathlib import Path
from typing import Callable

from pyusic.core.reasons import is_permanent
from pyusic.core.playqueue import PlayQueue
from pyusic.core.sleep import SleepTimer
from pyusic.core.youtube import ResolveCache, Store, Stream, Track, choose, resolve

STREAM_MODES = ["auto", "opus", "hls"]
STREAM_LABELS = {"auto": "auto (Opus, HLS if refused)", "opus": "Opus only (~143k, best)", "hls": "HLS only (AAC ~133k, most compatible)"}
# yt-dlp format used only on the old slow path (mpv's own ytdl hook)
HLS_FORMAT = "ba[protocol^=m3u8]/bestaudio/best"


class Session:
    def __init__(self, store: Store, make_player: Callable) -> None:
        self.store = store
        self.player = make_player(self._player_event, store.settings["volume"])
        self.queue = PlayQueue()
        self.current: Track | None = None
        self.position = 0.0
        self.duration = 0.0
        self.paused = True
        self.loading = False
        self.volume = float(store.settings["volume"])
        self.muted = False
        self.shuffle = bool(store.settings["shuffle"])
        self.repeat = store.settings["repeat"]
        self.stream = store.settings.get("stream") if store.settings.get("stream") in STREAM_MODES else "auto"
        self.normalize = bool(store.settings.get("normalize", False))
        self.resolved = ResolveCache()
        self.offline: dict[str, Path] = {}
        self.errors_in_a_row = 0
        self.sleep = SleepTimer()
        self._sleep_base: float | None = None   # volume before the fade-out started
        self._sleep_shown = -1
        self._shown_sec = -1
        self._direct_for: str | None = None   # track id currently playing from a pre-resolved URL
        self._hls_for: str | None = None      # track id currently playing via the HLS fallback
        # listening statistics (optional: a front-end sets `stats` to a core.stats.Stats)
        self.stats = None
        self._stat_track: Track | None = None
        self._stat_play_id = ""
        self._stat_ms = 0.0
        self._stat_pos: float | None = None

    # ---- hooks a front-end overrides (default: nothing) ----
    def ui_now(self) -> None: ...
    def ui_rows(self) -> None: ...
    def ui_progress(self) -> None: ...
    def ui_volume(self) -> None: ...
    def ui_dead_changed(self) -> None: ...
    def ui_art_clear(self) -> None: ...
    def ui_track_started(self, track: Track) -> None: ...
    def say(self, message: str, severity: str = "information", timeout: float | None = None) -> None: ...

    def spawn(self, coro, **kw):
        """Run a coroutine in the background. The TUI overrides this with Textual's worker."""
        return asyncio.ensure_future(coro)

    async def play_pos(self, pos: int) -> None:
        await self.play_track(self.queue.select(pos))

    # ---- listening statistics: time-pos deltas while playing (seeks and pauses never count) ----
    def stat_flush(self) -> None:
        """Write the listening time gathered so far as one slice; called on pause, track change, stop and exit."""
        t, ms = self._stat_track, int(self._stat_ms)
        self._stat_ms, self._stat_pos = 0.0, None
        if self.stats is None or t is None or ms <= 0:
            return
        try:
            self.stats.record({"id": t.id, "title": t.title, "channel": t.channel, "duration": t.duration, "topic": t.topic},
                              ms, self._stat_play_id, "tui")
            self.stats.flush()
        except (ValueError, OSError):
            pass

    def _stat_begin(self, track: Track) -> None:
        self.stat_flush()
        self._stat_track, self._stat_play_id = track, uuid.uuid4().hex

    def _stat_tick(self, pos: float) -> None:
        last, self._stat_pos = self._stat_pos, pos
        if last is not None and 0 < pos - last < 3.0 and not self.paused:
            self._stat_ms += (pos - last) * 1000
            if self._stat_ms >= 60_000:
                self.stat_flush()

    async def play_track(self, track: Track, at: float = 0) -> None:
        self._stat_begin(track)
        self.current = track
        self.position, self.duration, self.loading, self.paused = 0.0, float(track.duration), True, False
        self._shown_sec = -1
        self.ui_now()
        self.ui_rows()
        self.ui_track_started(track)
        local = self.offline.get(track.id)
        self._hls_for = None
        self._direct_for = None
        if track.is_local_file:                 # a file on this machine: no yt-dlp, no stream choice
            await self.player.play(track.url, start=at, title=track.media_title)
        elif local and local.exists():
            await self.player.play(str(local), start=at, title=track.media_title)
        else:
            res = self.resolved.get(track.id)
            if res is None:
                res = await resolve(track)
                if res is not None:
                    self.resolved.put(track.id, res)
                if self.current is not track:    # the user changed track while resolving
                    return
            choice = choose(res, self.stream) if res is not None else None
            if choice is not None:
                stream, kind = choice
                self._direct_for = track.id
                self._hls_for = track.id if kind == "hls" else None
                self.ui_now()
                await self.player.play(stream.url, user_agent=stream.user_agent, start=at, title=track.media_title)
            elif self.stream == "hls":
                self._hls_for = track.id
                await self.player.play(track.url, HLS_FORMAT, start=at, title=track.media_title)
            else:
                await self.player.play(track.url, start=at, title=track.media_title)
        self.spawn(self.prefetch_next(), group="prefetch", exclusive=True)

    def next_candidate(self) -> Track | None:
        """The track that will play after this one, if we can know it without side effects."""
        q = self.queue
        if self.repeat == "one" and self.current:
            return None
        if q.up_next:
            return q.up_next[0]
        if q.pos + 1 < len(q.order):
            return q.tracks[q.order[q.pos + 1]]
        if self.repeat == "all" and not self.shuffle and q.order:
            return q.tracks[q.order[0]]
        return None

    async def prefetch_next(self) -> None:
        await asyncio.sleep(3)    # let the current track start first
        t = self.next_candidate()
        if not t or t.is_local_file:
            return
        local = self.offline.get(t.id)
        if (local and local.exists()) or self.resolved.get(t.id):
            return
        r = await resolve(t)
        if r:
            self.resolved.put(t.id, r)

    async def advance(self, step: int, auto: bool = False) -> None:
        dead_now = self.current is not None and self.store.is_dead(self.current.id)
        if auto and self.repeat == "one" and self.current and not dead_now:
            await self.play_track(self.current)    # also right for a track that came from up-next
            return
        skip = lambda t: self.store.is_dead(t.id)
        if step > 0 and self.queue.up_next:
            t = self.queue.pop_next(skip=skip)
            if t is not None:
                await self.play_track(t)
                return
            # every up-next track was unavailable: carry on with the playlist
        if not self.queue:
            return
        # a dead track under "repeat one" must not be replayed forever: move on as a manual next would
        nxt = self.queue.step(step, self.repeat, self.shuffle, auto and not (dead_now and self.repeat == "one"),
                              skip=skip)
        if nxt is None:
            await self.stop_playback()
        else:
            await self.play_pos(nxt)

    async def stop_playback(self) -> None:
        self.stat_flush()
        await self.player.stop()
        self.current = None
        self.paused, self.loading, self.position, self.duration = True, False, 0.0, 0.0
        self.ui_art_clear()
        self.ui_now()
        self.ui_rows()

    def _cached_hls(self) -> Stream | None:
        """The HLS stream already resolved for the current track, if any."""
        if self.current is None:
            return None
        res = self.resolved.get(self.current.id)
        return res.hls if res is not None else None

    # mpv → session (runs on the event loop)
    def _player_event(self, kind: str, name: str, value: object) -> None:
        val = value
        if kind == "prop":
            if name == "time-pos" and value is not None:
                self.position = float(value)
                self._stat_tick(self.position)
                self.errors_in_a_row = 0
                if self.loading:
                    self.loading = False
                    if self.current is not None and self.store.is_dead(self.current.id):
                        self.store.revive(self.current.id)     # it plays after all
                        self.ui_dead_changed()
                    self.ui_now()
                if int(self.position) != self._shown_sec:
                    self._shown_sec = int(self.position)
                    self.ui_progress()
            elif name == "duration" and value:
                self.duration = float(value)
                self.ui_progress()
            elif name == "pause":
                self.paused = bool(value)
                self.stat_flush()
                self.ui_now()
                self.ui_rows()
            elif name == "volume" and value is not None:
                self.volume = float(value)
                self.ui_volume()
            elif name == "mute":
                self.muted = bool(value)
                self.ui_volume()
        elif kind == "end" and self.current is not None:
            if name == "eof":
                self.spawn(self.advance(1, auto=True))
            elif name == "error" and self.stream == "auto" and self._direct_for == self.current.id \
                    and self._hls_for != self.current.id and self._cached_hls() is not None:
                # direct Opus refused: switch to the HLS already resolved, no new yt-dlp call
                hls = self._cached_hls()
                self._hls_for = self.current.id
                self.say(f"{self.player.why(val) or 'stream failed'} — switching to HLS", timeout=3)
                self.ui_now()
                self.spawn(self.player.play(hls.url, user_agent=hls.user_agent, title=self.current.media_title))
            elif name == "error" and self._direct_for == self.current.id and self.stream != "auto":
                # a pre-resolved URL failed (expired?): go through the normal, slower path once
                self.resolved.drop(self.current.id)
                self._direct_for = None
                fmt = HLS_FORMAT if self.stream == "hls" else None
                self.spawn(self.player.play(self.current.url, fmt, title=self.current.media_title))
            elif name == "error" and self.stream == "auto" and self._hls_for != self.current.id \
                    and not self.current.is_local_file and not is_permanent(self.player.why(val)):
                # direct streams are sometimes refused (HTTP 403) by YouTube: retry once through HLS
                self._hls_for = self.current.id
                self.say(f"{self.player.why(val) or 'stream failed'} — retrying via HLS", timeout=3)
                self.ui_now()
                self.spawn(self.player.play(self.current.url, HLS_FORMAT, title=self.current.media_title))
            elif name == "error":
                reason = self.player.why(val)
                if is_permanent(reason):
                    # gone for good: remember it and skip it, without counting it as a failure in a row
                    self.store.mark_dead(self.current.id, reason)
                    self.ui_dead_changed()
                    self.say(f"“{self.current.title}” is unavailable ({reason}) — skipping", severity="warning")
                    self.spawn(self.advance(1, auto=True))
                    return
                self.errors_in_a_row += 1
                why = f" ({reason})" if (reason or val) else ""
                if self.errors_in_a_row >= 3:
                    self.say(f"Playback keeps failing{why}. Stopped. Press U to check yt-dlp.", severity="error", timeout=10)
                    self.errors_in_a_row = 0
                    self.spawn(self.stop_playback())
                else:
                    self.say(f"Can't play “{self.current.title}”{why} — skipping", severity="warning")
                    self.spawn(self.advance(1, auto=True))

    # ---- commands (what a remote, a key or a button asks for) ----

    async def toggle_pause(self) -> None:
        await self.player.cmd("cycle", "pause")

    async def prev(self) -> None:
        if self.position > 4 or self.queue.pos <= 0:
            await self.player.cmd("seek", 0, "absolute")
        else:
            await self.advance(-1)

    async def seek(self, secs: float) -> None:
        if self.current:
            await self.player.cmd("seek", secs, "relative")

    async def change_volume(self, delta: float) -> None:
        await self.player.cmd("set_property", "volume", max(0, min(130, self.volume + delta)))

    async def toggle_mute(self) -> None:
        await self.player.cmd("cycle", "mute")

    def toggle_shuffle(self) -> None:
        self.shuffle = not self.shuffle
        self.queue.reshuffle(self.shuffle)
        self.ui_now()

    def cycle_repeat(self) -> None:
        self.repeat = {"off": "all", "all": "one", "one": "off"}[self.repeat]
        self.ui_now()

    def cycle_stream(self) -> None:
        self.stream = STREAM_MODES[(STREAM_MODES.index(self.stream) + 1) % len(STREAM_MODES)]
        self.store.settings["stream"] = self.stream
        self.store.save()
        self.say(f"stream: {STREAM_LABELS[self.stream]} (applies from the next track)", timeout=3)

    async def toggle_normalize(self) -> None:
        self.normalize = not self.normalize
        self.store.settings["normalize"] = self.normalize
        self.store.save()
        await self.player.set_normalize(self.normalize)
        self.say(f"loudness normalisation: {'on' if self.normalize else 'off'}", timeout=2)

    def toggle_favorite(self, t: Track) -> bool:
        added = self.store.toggle_fav(t)
        self.say(f"{'★ added to' if added else 'removed from'} favorites: {t.title}", timeout=2)
        return added

    def enqueue(self, t: Track, front: bool = False) -> int:
        place = self.queue.enqueue(t, front)
        self.say(f"Up next #{place}: {t.title}", timeout=2)
        return place

    # ---- sleep timer ----

    def set_sleep(self, minutes: float) -> None:
        if minutes != self.sleep.minutes_left() or not self.sleep.active:
            self.sleep.start(minutes)
        asyncio.create_task(self._restore_volume())
        self.say(f"sleep timer: {int(minutes)} min" if minutes else "sleep timer: off", timeout=2)
        self._sleep_shown = -1
        self.ui_now()

    async def _restore_volume(self) -> None:
        if self._sleep_base is not None:
            await self.player.cmd("set_property", "volume", self._sleep_base)
            self._sleep_base = None

    async def sleep_tick(self) -> None:
        if not self.sleep.active:
            return
        if self.sleep.expired():
            self.sleep.cancel()
            if self.current is not None and not self.paused:
                await self.player.cmd("set_property", "pause", True)
            await self._restore_volume()
            self.say("sleep timer: paused", timeout=5)
            self.ui_now()
            return
        f = self.sleep.volume_factor()
        if f < 1.0:
            if self._sleep_base is None:
                self._sleep_base = self.volume
            await self.player.cmd("set_property", "volume", self._sleep_base * f)
        mins = self.sleep.minutes_left()
        if mins != self._sleep_shown:
            self._sleep_shown = mins
            self.ui_now()
