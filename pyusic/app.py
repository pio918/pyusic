"""pyusic — a friendly YouTube-playlist music player for the terminal."""
from __future__ import annotations

import asyncio
import shutil
import signal
import sys
import tomllib
from pathlib import Path

import numpy as np
from PIL import Image as PILImage, ImageDraw
from rich.table import Table
from rich.text import Text
from textual import events, on
from textual.app import App, ComposeResult
from textual.binding import Binding
from textual.containers import Horizontal, Vertical, VerticalScroll
from textual.message import Message
from textual.screen import ModalScreen
from textual.theme import Theme
from textual.widgets import Footer, Input, Label, OptionList, Static
from textual.widgets.option_list import Option
from textual_image.widget import Image, get_cell_size

try:  # sixel only has 256 colours: dither them, otherwise gradients band badly
    import textual_image._sixel as _sx

    _qcache: dict = {}

    def _dithered_quantize(image, options):  # noqa: ANN001
        key = (image.size, hash(image.tobytes()))
        if key not in _qcache:
            _qcache.clear()
            pal = image.quantize(colors=options.colors, method=PILImage.Quantize.MEDIANCUT)
            _qcache[key] = image.quantize(palette=pal, dither=PILImage.Dither.FLOYDSTEINBERG)
        return _qcache[key]

    _sx._quantize_rgb_image = _dithered_quantize
except Exception:  # library layout changed: fall back to its default quality
    pass

from . import viz
from .helptext import render_help
from .history import History, push
from .control import Control, send as ctl_send
from .player import Player, PlayerError, is_permanent
from .playqueue import PlayQueue
from .sleep import SleepTimer
from .covers import get_thumbnail
from .youtube import (MUSIC_ROOT, Downloader, clean, is_local_path, make_zip, offline_index, safe_name, Store, Track, YtError, fetch_playlist, search, radio, ytdlp_update, ResolveCache, resolve, choose, Stream)

# --------------------------------------------------------------------------- theme

DEFAULT_PALETTE = {
    "mode": "dark", "accent": "#89b4fa", "selection": "#45475a", "muted": "#585b70",
    "background": "#1e1e2e", "dark_background": "#181825", "darker_background": "#11111b",
    "lighter_background": "#313244", "foreground": "#cdd6f4", "dark_foreground": "#7f849c",
    "red": "#f38ba8", "yellow": "#f9e2af", "green": "#a6e3a1", "magenta": "#f5c2e7",
    "cyan": "#94e2d5", "blue": "#89b4fa",
}


def load_palette() -> dict:
    pal = dict(DEFAULT_PALETTE)
    try:  # follow the current Omarchy theme
        path = Path.home() / ".local/state/omarchy/current/theme/colors.toml"
        pal.update(tomllib.loads(path.read_text()))
    except (OSError, ValueError):
        pass
    return pal


P = load_palette()


def fmt_time(sec: float | int | None) -> str:
    if not sec or sec < 0:
        return "0:00"
    sec = int(sec)
    h, rem = divmod(sec, 3600)
    m, s = divmod(rem, 60)
    return f"{h}:{m:02d}:{s:02d}" if h else f"{m}:{s:02d}"


def placeholder_art(size: int = 600) -> PILImage.Image:
    """A little vinyl record for when there is no cover yet."""
    img = PILImage.new("RGB", (size, size), P["dark_background"])
    d = ImageDraw.Draw(img)
    c = size // 2
    for r, col in ((c - 8, P["lighter_background"]), (c - 24, P["dark_background"]),
                   (c - 40, P["lighter_background"]), (c - 56, P["dark_background"]),
                   (c - 72, P["lighter_background"]), (size // 6, P["accent"]),
                   (size // 24, P["dark_background"])):
        d.ellipse((c - r, c - r, c + r, c + r), fill=col)
    return img


# --------------------------------------------------------------------------- widgets


class Slider(Static):
    """A clickable horizontal bar: `left ━━━●──── right`."""

    ALLOW_SELECT = False

    class Changed(Message):
        def __init__(self, slider: "Slider", fraction: float, final: bool) -> None:
            super().__init__()
            self.slider, self.fraction, self.final = slider, fraction, final

    def __init__(self, **kw) -> None:
        super().__init__(**kw)
        self.left, self.right, self.fraction = "", "", 0.0
        self.dragging = False

    def set(self, fraction: float, left: str = "", right: str = "") -> None:
        if self.dragging:  # don't fight the user's pointer
            self.left, self.right = left, right
            return
        self.fraction, self.left, self.right = max(0.0, min(1.0, fraction)), left, right
        self.refresh()

    def _bar_width(self) -> int:
        return max(4, self.size.width - len(self.left) - len(self.right) - 2)

    def render(self) -> Text:
        n = self._bar_width()
        filled = int(round(self.fraction * (n - 1)))
        t = Text()
        t.append(self.left + " ", style=P["dark_foreground"])
        t.append("━" * filled, style=f"bold {P['accent']}")
        t.append("●", style=f"bold {P['foreground']}")
        t.append("─" * (n - filled - 1), style=P["muted"])
        t.append(" " + self.right, style=P["dark_foreground"])
        return t

    def _frac(self, x: float) -> float:
        return max(0.0, min(1.0, (x - len(self.left) - 1) / max(1, self._bar_width() - 1)))

    def on_mouse_down(self, event: events.MouseDown) -> None:
        self.dragging = True
        self.capture_mouse()
        self.fraction = self._frac(event.x)
        self.refresh()
        self.post_message(self.Changed(self, self.fraction, False))
        event.stop()

    def on_mouse_move(self, event: events.MouseMove) -> None:
        if self.dragging:
            self.fraction = self._frac(event.x)
            self.refresh()
            self.post_message(self.Changed(self, self.fraction, False))
            event.stop()

    def on_mouse_up(self, event: events.MouseUp) -> None:
        if self.dragging:
            self.dragging = False
            self.release_mouse()
            self.fraction = self._frac(event.x)
            self.refresh()
            self.post_message(self.Changed(self, self.fraction, True))
            event.stop()


class Visualizer(Static):
    """Spectrum / waveform / VU display fed by viz.Analyzer. The frame is built once per tick."""

    ALLOW_SELECT = False

    def __init__(self, **kw) -> None:
        super().__init__(**kw)
        self._lines: list[Text] = []
        self._quiet = 0

    def clear(self) -> None:
        self._lines, self._quiet = [], 0
        self.refresh()

    def advance(self, a: viz.Analyzer, mode: str, scheme: str, gain: float, beat: float) -> bool:
        """Compute the next frame. Returns False when nothing changed (silence), to save redraws."""
        w, h = self.size
        if w < 6 or h < 1 or mode == "off":
            return False
        viz.set_flash(beat)
        if mode in ("bars", "mirror"):
            bars, peaks = a.update_spectrum(max(4, (w + 1) // 3), gain)
            if beat:  # the kick punches the bass end of the spectrum up
                bars = np.clip(bars + beat * 0.2 * np.clip(1 - np.arange(len(bars)) / (0.3 * len(bars)), 0, 1), 0, 1)
            draw = viz.draw_bars if mode == "bars" else viz.draw_mirror
            lines, energy = draw(bars, peaks, w, h, scheme, P), float(peaks.max())
        elif mode == "thin":
            bars, peaks = a.update_spectrum(w * 2, gain)
            if beat:
                bars = np.clip(bars + beat * 0.2 * np.clip(1 - np.arange(len(bars)) / (0.3 * len(bars)), 0, 1), 0, 1)
            lines, energy = viz.draw_thin(bars, peaks, w, h, scheme, P), float(peaks.max())
        elif mode == "wave":
            s = a.wave(w * 2, gain)
            lines, energy = viz.draw_wave(s, w, h, scheme, P), float(abs(s).max())
        else:  # vu
            lv = a.update_vu(gain)
            lines, energy = viz.draw_vu(lv, w, h, scheme, P), max(lv[2], lv[3])
        self._quiet = self._quiet + 1 if energy < 0.02 else 0
        if self._quiet > 3:        # silent for a few frames: the last frame is already empty
            return False
        self._lines = lines
        return True

    def render(self) -> Text:
        return Text("\n").join(self._lines) if self._lines else Text("")


class NowPanel(Vertical):
    def on_resize(self) -> None:
        self.app.call_after_refresh(self.app.fit_art)


class Ctl(Static):
    """A clickable chip that runs an app action."""

    ALLOW_SELECT = False

    def __init__(self, label: str, action: str, **kw) -> None:
        super().__init__(label, **kw)
        self.act = action

    def on_click(self) -> None:
        self.app.run_action(self.act)


class FilterInput(Input):
    class Close(Message):
        def __init__(self, clear: bool) -> None:
            super().__init__()
            self.clear = clear

    BINDINGS = [Binding("escape", "close", show=False)]

    def action_close(self) -> None:
        self.post_message(self.Close(True))

    def _on_input_submitted(self, event) -> None:  # noqa: ANN001
        event.stop()
        self.post_message(self.Close(False))


class Prompt(ModalScreen[str | None]):
    BINDINGS = [Binding("escape", "dismiss_none", show=False),
                Binding("up", "history_older", show=False), Binding("down", "history_newer", show=False)]

    def __init__(self, title: str, placeholder: str, hint: str = "", history: list[str] | None = None) -> None:
        super().__init__()
        self.title_text, self.placeholder, self.hint = title, placeholder, hint
        self.history = History(history or []) if history else None

    def compose(self) -> ComposeResult:
        with Vertical(id="dialog"):
            yield Label(self.title_text, id="dlg-title")
            yield Input(placeholder=self.placeholder)
            yield Label(self.hint + ("   " if self.hint else "") + "enter ✓   esc ✗", id="dlg-hint")

    def on_input_submitted(self, e: Input.Submitted) -> None:
        self.dismiss(e.value.strip() or None)

    def action_dismiss_none(self) -> None:
        self.dismiss(None)

    def _show_history(self, text: str) -> None:
        inp = self.query_one(Input)
        inp.value = text
        inp.cursor_position = len(text)

    def action_history_older(self) -> None:
        if self.history:
            self._show_history(self.history.older(self.query_one(Input).value))

    def action_history_newer(self) -> None:
        if self.history and self.history.browsing:
            self._show_history(self.history.newer())


class Confirm(ModalScreen[bool]):
    BINDINGS = [Binding("y,enter", "yes", show=False), Binding("n,escape", "no", show=False)]

    def __init__(self, text: str) -> None:
        super().__init__()
        self.text = text

    def compose(self) -> ComposeResult:
        with Vertical(id="dialog"):
            yield Label(self.text, id="dlg-title")
            yield Label("y / enter  yes     n / esc  no", id="dlg-hint")

    def action_yes(self) -> None:
        self.dismiss(True)

    def action_no(self) -> None:
        self.dismiss(False)


class Choice(ModalScreen[str | None]):
    BINDINGS = [Binding("f", "pick('folder')", show=False), Binding("z", "pick('zip')", show=False),
                Binding("escape", "pick('')", show=False)]

    def __init__(self, title: str, lines: list[str]) -> None:
        super().__init__()
        self.title_text, self.lines = title, lines

    def compose(self) -> ComposeResult:
        with Vertical(id="dialog"):
            yield Label(self.title_text, id="dlg-title")
            for l in self.lines:
                yield Label(l)
            yield Label("esc  cancel", id="dlg-hint")

    def action_pick(self, what: str) -> None:
        self.dismiss(what or None)


STREAM_MODES = ["auto", "opus", "hls"]
STREAM_LABELS = {"auto": "auto (Opus, HLS if refused)", "opus": "Opus only (~143k, best)", "hls": "HLS only (AAC ~133k, most compatible)"}
HLS_FORMAT = "ba[protocol^=m3u8]/bestaudio/best"


class UpNext(ModalScreen[None]):
    """The up-next queue: reorder / remove. Edits the PlayQueue directly."""
    BINDINGS = [Binding("escape,o,q", "close", show=False), Binding("d", "remove", show=False),
                Binding("K", "move(-1)", show=False), Binding("J", "move(1)", show=False),
                Binding("c", "clear", show=False)]

    def __init__(self, queue: PlayQueue) -> None:
        super().__init__()
        self.pq = queue

    def compose(self) -> ComposeResult:
        with Vertical(id="dialog"):
            yield Label("Up next", id="dlg-title")
            yield OptionList(id="upnext")
            yield Label("d remove   K J move   c clear   esc close", id="dlg-hint")

    def on_mount(self) -> None:
        self.fill(0)

    def fill(self, hl: int) -> None:
        ol = self.query_one("#upnext", OptionList)
        ol.clear_options()
        if not self.pq.up_next:
            ol.add_option(Option("(empty — press e on a track to queue it)", disabled=True))
            return
        for i, t in enumerate(self.pq.up_next, 1):
            ol.add_option(Option(Text(f"{i:>2}  {t.title}", overflow="ellipsis", no_wrap=True)))
        ol.highlighted = max(0, min(hl, len(self.pq.up_next) - 1))

    def _cur(self) -> int:
        return self.query_one("#upnext", OptionList).highlighted or 0

    def action_remove(self) -> None:
        i = self._cur()
        self.pq.remove(i)
        self.fill(i)

    def action_move(self, delta: int) -> None:
        self.fill(self.pq.move(self._cur(), delta))

    def action_clear(self) -> None:
        self.pq.up_next.clear()
        self.fill(0)

    def action_close(self) -> None:
        self.dismiss(None)


class Help(ModalScreen[None]):
    BINDINGS = [Binding("escape,q,question_mark,enter", "dismiss_none", show=False)]

    def compose(self) -> ComposeResult:
        with Vertical(id="help-dialog"):
            yield Label("pyusic — keys", id="dlg-title")
            with VerticalScroll(id="help-body"):
                yield Static(render_help())
            yield Label("↑↓ scroll   esc close", id="dlg-hint")

    def on_mount(self) -> None:
        self.query_one("#help-body", VerticalScroll).focus()

    def action_dismiss_none(self) -> None:
        self.dismiss(None)


# --------------------------------------------------------------------------- app

CSS = """

Screen { background: $yp-bg; color: $yp-fg; }
#body { height: 1fr; padding: 0 1; }
.panel { border: round $yp-muted; background: $yp-panel; border-title-color: $yp-dim;
          border-subtitle-color: $yp-dim; margin: 0 0; }
.panel:focus-within { border: round $yp-accent; border-title-color: $yp-accent; }
#sidebar { width: 28; }
#library { width: 1fr; }
#now { width: 30%; min-width: 40; max-width: 64; padding: 1 2; align-horizontal: center; }
OptionList { background: transparent; border: none; padding: 0 1; height: 1fr; }
OptionList:focus { border: none; }
OptionList > .option-list--option { padding: 0 1; }
OptionList > .option-list--option-highlighted { background: $yp-card; color: $yp-fg; text-style: bold; }
OptionList > .option-list--option-hover { background: $yp-card; }
OptionList:focus > .option-list--option-highlighted { background: $yp-sel; color: $yp-fg; }
#logo { height: 1; padding: 0 2; color: $yp-accent; text-style: bold; margin-bottom: 1; }
#filter { display: none; height: 3; margin: 0 1; border: round $yp-muted; background: $yp-bg; }
#filter:focus { border: round $yp-accent; }
#filter.-on { display: block; }
#empty { padding: 2 3; color: $yp-dim; display: none; }
#art { margin-bottom: 1; }
#np-title { width: 100%; text-style: bold; text-align: center; }
#np-artist { width: 100%; color: $yp-dim; text-align: center; margin-bottom: 1; }
Slider { height: 1; width: 100%; }
#controls { height: 1; width: 100%; margin-top: 1; align-horizontal: center; }
#toggles { height: 1; width: 100%; margin-top: 1; align-horizontal: center; }
.chip { width: auto; height: 1; padding: 0 2; margin: 0 1; background: $yp-card; color: $yp-fg; }
.chip:hover { background: $yp-sel; }
.chip.primary { background: $yp-accent; color: $yp-bg; text-style: bold; min-width: 10; text-align: center; }
.chip.primary:hover { background: $yp-fg; }
#toggles .chip { color: $yp-dim; }
#toggles .chip.-on { color: $yp-accent; background: $yp-sel; text-style: bold; }
#volume { margin-top: 1; }
.vizbox { border: round $yp-muted; background: $yp-panel; border-title-color: $yp-dim; padding: 0 1; }
#vizbox { height: 10; width: 100%; margin-top: 1; }
#vizwidebox { height: 11; margin: 0 1; }
.vizbox.-off { display: none; }
Visualizer { width: 100%; height: 1fr; }
Footer { background: $yp-bg; }
Footer .footer-key--key { color: $yp-accent; background: $yp-bg; }
Footer .footer-key--description { color: $yp-dim; background: $yp-bg; }
#dialog { width: 64; height: auto; background: $yp-panel; border: round $yp-accent; padding: 1 2;
           align-horizontal: center; }
#help-dialog { width: 76; max-width: 95%; height: 90%; background: $yp-panel; border: round $yp-accent; padding: 1 2; }
#help-body { height: 1fr; }
Prompt, Confirm, Help { align: center middle; background: $yp-bg 70%; }
#dlg-title { text-style: bold; color: $yp-accent; margin-bottom: 1; width: 100%; }
#dlg-hint { color: $yp-dim; margin-top: 1; width: 100%; }
Input { background: $yp-bg; border: tall $yp-muted; }
Input:focus { border: tall $yp-accent; }
"""


class Pyusic(App):
    ALLOW_SELECT = False  # it's a player, not a document: clicks must never select text
    CSS = CSS
    TITLE = "pyusic"
    BINDINGS = [
        Binding("space", "toggle", "Play/Pause"),
        Binding("n", "next", "Next"),
        Binding("p", "prev", "Prev"),
        Binding("left", "seek(-5)", show=False),
        Binding("right", "seek(5)", show=False),
        Binding("shift+left", "seek(-30)", show=False),
        Binding("shift+right", "seek(30)", show=False),
        Binding("plus,equals_sign", "volume(5)", show=False),
        Binding("minus", "volume(-5)", show=False),
        Binding("m", "mute", show=False),
        Binding("s", "shuffle", "Shuffle"),
        Binding("r", "repeat", "Repeat"),
        Binding("f", "favorite", "Favorite"),
        Binding("l", "normalize", "Loudness", show=False),
        Binding("z", "sleep_cycle", "Sleep timer", show=False),
        Binding("e", "enqueue", "Queue", show=False),
        Binding("E", "enqueue(True)", show=False),
        Binding("o", "show_queue", "Up next", show=False),
        Binding("Q", "quality", "Stream quality", show=False),
        Binding("U", "update_ytdlp", "Update yt-dlp", show=False),
        Binding("v", "viz_mode", "Visualizer"),
        Binding("c", "viz_color", show=False),
        Binding("w", "viz_place", "Wide viz", show=False),
        Binding("b", "viz_beat", show=False),
        Binding("left_square_bracket", "viz_gain(-0.1)", show=False),
        Binding("right_square_bracket", "viz_gain(0.1)", show=False),
        Binding("a", "add", "Add playlist"),
        Binding("g", "search", "Search"),
        Binding("R", "radio", "Radio", show=False),
        Binding("slash", "filter", "Filter"),
        Binding("u", "refresh", "Refresh", show=False),
        Binding("d", "remove", "Remove"),
        Binding("D", "download", "Download"),
        Binding("x", "cancel_download", show=False),
        Binding("question_mark", "help", "Help"),
        Binding("q", "quit", "Quit"),
    ]

    def get_css_variables(self) -> dict[str, str]:
        v = super().get_css_variables()
        v.update({
            "yp-bg": P["background"], "yp-panel": P["dark_background"], "yp-sel": P["selection"],
            "yp-muted": P["muted"], "yp-accent": P["accent"], "yp-fg": P["foreground"],
            "yp-dim": P["dark_foreground"], "yp-card": P["lighter_background"],
        })
        return v

    def make_theme(self, name: str) -> Theme:
        return Theme(
            name=name, primary=P["accent"], secondary=P["magenta"], accent=P["accent"],
            warning=P["yellow"], error=P["red"], success=P["green"], foreground=P["foreground"],
            background=P["background"], surface=P["dark_background"], panel=P["lighter_background"],
            dark=P.get("mode", "dark") != "light",
        )

    def check_theme(self) -> None:
        """Follow Omarchy theme switches while running (read-only: we never write to the system)."""
        new = load_palette()
        if new == P:
            return
        P.clear()
        P.update(new)
        self._theme_n = getattr(self, "_theme_n", 0) + 1
        name = f"omarchy-{self._theme_n}"
        self.register_theme(self.make_theme(name))
        self.theme = name
        self.refresh_css()
        self._pulse_level = None
        # re-render everything that bakes colours into Rich text
        ol = self.query_one("#tracks", OptionList)
        for i in range(len(self.view)):
            ol.replace_option_prompt_at_index(i, self.row(i))
        self.refresh_sidebar()
        self.update_now_ui()
        if self.current is None:
            self.set_art(None)
        for sl in self.query(Slider):
            sl.refresh()

    def __init__(self, start_url: str | None = None, resume: bool = True) -> None:
        super().__init__()
        self.start_url = start_url
        self.store = Store()
        if not resume:                       # --no-resume: forget the saved position for good
            self.store.settings.pop("resume", None)
            self.store.save()
        self.player = Player(self._player_event, self.store.settings["volume"])
        # library view
        self.all_tracks: list[Track] = []   # tracks of the opened list (unfiltered)
        self.view: list[Track] = []         # after filtering
        self.sidebar_ids: list[str] = []    # option ids; "pl:<i>" or "search"
        self.search_results: tuple[str, list[Track]] | None = None
        self.opened: str | None = None      # id of the opened sidebar entry
        # playback
        self.queue = PlayQueue()
        self.current: Track | None = None
        self.position = 0.0
        self.duration = 0.0
        self.paused = True
        self.loading = False
        self.volume = float(self.store.settings["volume"])
        self.muted = False
        self.shuffle = bool(self.store.settings["shuffle"])
        self.repeat = self.store.settings["repeat"]
        self._shown_sec = -1
        self.art_src = None
        self.stream = self.store.settings.get("stream") if self.store.settings.get("stream") in STREAM_MODES else "auto"
        self.normalize = bool(self.store.settings.get("normalize", False))
        self.sleep = SleepTimer()
        self._sleep_base: float | None = None   # volume before the fade-out started
        self._sleep_shown = -1
        self.resolved = ResolveCache()
        self.resume: dict | None = self.store.settings.get("resume") if resume and isinstance(self.store.settings.get("resume"), dict) else None
        self.queue_src: str | None = None    # url of the saved playlist the queue came from
        self._direct_for: str | None = None   # track id currently playing from a pre-resolved URL
        self._hls_for: str | None = None   # track id currently playing via the HLS fallback
        self.analyzer: viz.Analyzer | None = None
        st = self.store.settings
        self.viz_mode = st.get("viz_mode") if st.get("viz_mode") in viz.MODES else "bars"
        self.viz_scheme = st.get("viz_color") if st.get("viz_color") in viz.COLORS else "theme"
        self.viz_gain = float(st.get("viz_gain", 1.0))
        self.viz_place = st.get("viz_place") if st.get("viz_place") in ("panel", "wide") else "panel"
        self.viz_beat = bool(st.get("viz_beat", True))
        self.beat = 0.0
        self._viz_idle = 0
        self._viz_frame = 0
        self._pulse_level: float | None = None
        self.errors_in_a_row = 0
        self.cover_rev = 0
        self.control = Control(self.remote_command)
        self.offline: dict[str, Path] = {}
        self.dl_status = ""
        self.lib_title = ""
        self.downloader: Downloader | None = None

    # ----------------------------------------------------------------- layout

    def compose(self) -> ComposeResult:
        with Horizontal(id="body"):
            with Vertical(id="sidebar", classes="panel"):
                yield Static("pyusic", id="logo")
                yield OptionList(id="playlists")
            with Vertical(id="library", classes="panel"):
                yield FilterInput(placeholder="filter tracks…", id="filter")
                yield OptionList(id="tracks")
                yield Static("", id="empty")
            with NowPanel(id="now", classes="panel"):
                yield Image(placeholder_art(), id="art")
                yield Static("Nothing playing", id="np-title")
                yield Static("pick a track and press enter", id="np-artist")
                yield Slider(id="progress")
                with Horizontal(id="controls"):
                    yield Ctl("prev", "prev", classes="chip")
                    yield Ctl("play", "toggle", id="play", classes="chip primary")
                    yield Ctl("next", "next", classes="chip")
                with Horizontal(id="toggles"):
                    yield Ctl("shuffle", "shuffle", id="shuffle", classes="chip")
                    yield Ctl("repeat", "repeat", id="repeat", classes="chip")
                yield Slider(id="volume")
                with Vertical(id="vizbox", classes="vizbox"):
                    yield Visualizer(id="viz")
        with Vertical(id="vizwidebox", classes="vizbox"):
            yield Visualizer(id="vizwide")
        yield Footer()

    async def on_mount(self) -> None:
        for sig in (signal.SIGTERM, signal.SIGHUP):  # closing the terminal must clean up, not strand state
            try:
                asyncio.get_running_loop().add_signal_handler(sig, self.exit)
            except (NotImplementedError, RuntimeError):
                pass
        self.register_theme(self.make_theme("omarchy"))
        self.theme = "omarchy"
        self.set_interval(1.5, self.check_theme)
        self.set_interval(1, self.sleep_tick)
        self.query_one("#sidebar").border_title = "playlists"
        self.query_one("#now").border_title = "now playing"
        self.query_one("#art").styles.visibility = "visible"
        self.query_one("#vizwidebox").border_title = "visualizer"
        self.apply_viz_layout()
        self.offline = offline_index()
        await self.start_visualizer()
        try:
            await self.control.start()
            self.set_interval(4, self.control.heartbeat)
        except OSError as e:
            self.notify(f"Remote control unavailable: {e}", severity="warning")
        self.refresh_sidebar()
        self.update_now_ui()
        try:
            await self.player.start()
            if self.normalize:
                await self.player.set_normalize(True)
        except PlayerError as e:
            self.notify(str(e), severity="error", timeout=10)
        if self.start_url:
            self.run_worker(self.add_playlist(self.start_url), exclusive=False)
        elif not self.store.playlists and self.store.favorites:
            self.open_entry("fav")
        elif self.store.playlists:
            urls = [p["url"] for p in self.store.playlists]
            self.open_entry(f"pl:{urls.index(self.resume['url'])}" if self.resume and self.resume.get("url") in urls else "pl:0")
        else:
            self.show_empty()
        self.query_one("#playlists").focus()

    async def on_unmount(self) -> None:
        self.store.settings.update(volume=int(self._sleep_base or self.volume), shuffle=self.shuffle, repeat=self.repeat, stream=self.stream)
        if self.current and self.queue_src and self.position > 5 and not self.current.is_local_file:
            self.store.settings["resume"] = {"url": self.queue_src, "track": self.current.id, "pos": int(self.position)}
        elif self.resume is None and not self.current:
            self.store.settings.pop("resume", None)
        self.store.save()
        if self.analyzer:
            await self.analyzer.close()
        await self.control.close()
        await self.player.close()

    def on_resize(self) -> None:
        self.call_after_refresh(self.fit_art)

    def fit_art(self) -> None:
        """Largest square (in pixels, whatever the font's cell shape) that fits the panel."""
        now = self.query_one("#now")
        viz_rows = 0 if self.query_one("#vizbox").has_class("-off") else 11
        w, avail = now.content_size.width, now.content_size.height - 13 - viz_rows
        if w < 6:
            return
        try:
            cell = get_cell_size()
        except Exception:
            cell = type("C", (), {"width": 10, "height": 20})()
        ratio = cell.width / cell.height
        h = max(4, min(round(w * ratio), avail))
        w = max(8, min(w, round(h / ratio)))
        art = self.query_one("#art")
        art.styles.width, art.styles.height = w, h
        self._art_px = (round(w * cell.width), round(h * cell.height))
        self.render_art()

    def set_art(self, img: PILImage.Image | None) -> None:
        self.art_src = img or placeholder_art()
        if img is not None:
            self.cover_rev += 1
            self.control.save_cover(img, self.cover_rev)
            self.publish_status()
        self.render_art()

    def render_art(self) -> None:
        """Hand the widget an image already at its final pixel size (Lanczos), so nothing is re-scaled coarsely."""
        src = self.art_src or placeholder_art()
        px = getattr(self, "_art_px", None)
        art = self.query_one("#art", Image)
        if src is None:
            return
        art.image = src.resize(px, PILImage.LANCZOS) if px and px[0] > 0 and px[1] > 0 else src

    # ----------------------------------------------------------------- sidebar / library

    def refresh_sidebar(self) -> None:
        ol = self.query_one("#playlists", OptionList)
        ol.clear_options()
        self.sidebar_ids = []
        if self.store.favorites:
            ol.add_option(Option(Text(f"★ Favorites ({len(self.store.favorites)})"), id="fav"))
            self.sidebar_ids.append("fav")
        for i, p in enumerate(self.store.playlists):
            ol.add_option(Option(Text(clean(p["name"])), id=f"pl:{i}"))
            self.sidebar_ids.append(f"pl:{i}")
        if self.search_results:
            ol.add_option(Option(Text.assemble(("search ", P["dark_foreground"]), self.search_results[0]), id="search"))
            self.sidebar_ids.append("search")
        if self.opened in self.sidebar_ids:
            ol.highlighted = self.sidebar_ids.index(self.opened)

    def show_empty(self, text: str | None = None) -> None:
        empty = self.query_one("#empty", Static)
        tracks = self.query_one("#tracks")
        if text is None and self.store.playlists:
            empty.display = False
            tracks.display = True
            return
        empty.update(text or (
            "[b]Welcome to pyusic[/b]\n\nNo playlists yet.\n\n"
            "Press [b]a[/b] and paste a YouTube playlist URL,\n"
            "or press [b]g[/b] to search YouTube."))
        empty.display = True
        tracks.display = False

    @on(OptionList.OptionSelected, "#playlists")
    def _playlist_selected(self, e: OptionList.OptionSelected) -> None:
        self.open_entry(e.option.id)
        self.query_one("#tracks").focus()

    def open_entry(self, entry_id: str | None) -> None:
        if not entry_id:
            return
        self.opened = entry_id
        self.query_one("#filter", FilterInput).value = ""
        if entry_id == "search" and self.search_results:
            self.set_tracks(self.search_results[0], self.search_results[1])
            return
        if entry_id == "fav":
            self.set_tracks("★ Favorites", list(self.store.favorites))
            return
        idx = int(entry_id.split(":")[1])
        pl = self.store.playlists[idx]
        cached = self.store.load_cached(pl["url"])
        if cached:
            self.set_tracks(pl["name"], cached[0])
            if self.store.needs_refresh(pl["url"], cached[1]):
                self.run_worker(self.reload_playlist(idx, quiet=True), exclusive=False)
        else:
            self.set_tracks(pl["name"], [])
            self.show_empty("Loading playlist…")
            self.run_worker(self.reload_playlist(idx), exclusive=False)

    def set_tracks(self, title: str, tracks: list[Track]) -> None:
        self.all_tracks = tracks
        self.lib_title = clean(title)
        self.refresh_lib_title()
        self.apply_filter()
        self.highlight_resume()

    def highlight_resume(self) -> None:
        """At startup, put the cursor on the track we were playing last time."""
        r = self.resume
        if not r or self.current is not None:
            return
        for i, t in enumerate(self.view):
            if t.id == r.get("track"):
                self.query_one("#tracks", OptionList).highlighted = i
                self.notify(f"space resumes “{t.title}” at {fmt_time(r.get('pos', 0))}", timeout=5)
                return

    def refresh_lib_title(self) -> None:
        extra = f"   downloading {self.dl_status}" if self.dl_status else ""
        self.query_one("#library").border_title = self.lib_title + extra

    def apply_filter(self) -> None:
        q = self.query_one("#filter", FilterInput).value.strip().lower()
        self.view = [t for t in self.all_tracks if q in t.title.lower() or q in t.channel.lower()] if q \
            else list(self.all_tracks)
        total = sum(t.duration for t in self.view)
        sub = f"{len(self.view)} tracks · {fmt_time(total)}" if self.view else ""
        n_off = sum(1 for t in self.view if t.id in self.offline or t.is_local_file)
        if sub and n_off:
            sub += f" · {n_off} offline"
        self.query_one("#library").border_subtitle = sub
        ol = self.query_one("#tracks", OptionList)
        ol.clear_options()
        ol.add_options([Option(self.row(i), id=str(i)) for i in range(len(self.view))])
        if self.view:
            ol.highlighted = 0
            self.show_empty()
            self.query_one("#empty").display = False
            ol.display = True
        elif self.all_tracks:
            self.show_empty("No tracks match your filter.")
        elif self.opened and self.store.playlists:
            pass

    def row(self, i: int) -> Table:
        t = self.view[i]
        playing = self.current is not None and t.id == self.current.id
        g = Table.grid(expand=True, padding=(0, 1))
        g.add_column(width=3, justify="right", no_wrap=True)
        g.add_column(ratio=5, no_wrap=True, overflow="ellipsis")
        g.add_column(ratio=2, no_wrap=True, overflow="ellipsis")
        g.add_column(width=7, justify="right", no_wrap=True)
        if playing:
            acc = f"bold {P['accent']}"
            g.add_row(Text(">" if not self.paused else "=", style=acc), Text(t.title, style=acc),
                      Text(t.channel, style=P["accent"]), Text(fmt_time(t.duration), style=P["accent"]))
        elif self.store.is_dead(t.id):
            dim = P["dark_foreground"]     # unavailable: greyed out, struck through, skipped by playback
            g.add_row(Text("✗", style=dim), Text(t.title, style=f"strike {dim}"),
                      Text(t.channel, style=dim), Text(fmt_time(t.duration), style=dim))
        else:
            dim = P["dark_foreground"]
            g.add_row(Text("★" if self.store.is_fav(t.id) else str(i + 1), style=P["accent"] if self.store.is_fav(t.id) else dim), Text(t.title), Text(t.channel, style=dim),
                      Text(fmt_time(t.duration), style=dim))
        return g

    def refresh_rows(self) -> None:
        """Re-render rows so the 'playing' marker follows the current track."""
        ol = self.query_one("#tracks", OptionList)
        for i, t in enumerate(self.view):
            is_cur = self.current is not None and t.id == self.current.id
            if is_cur or getattr(self, "_marked", None) == t.id:
                ol.replace_option_prompt_at_index(i, self.row(i))
        self._marked = self.current.id if self.current else None

    @on(FilterInput.Changed, "#filter")
    def _filter_changed(self) -> None:
        self.apply_filter()

    @on(FilterInput.Close)
    def _filter_close(self, e: FilterInput.Close) -> None:
        f = self.query_one("#filter", FilterInput)
        if e.clear:
            f.value = ""
            f.remove_class("-on")
        self.query_one("#tracks").focus()

    def action_filter(self) -> None:
        f = self.query_one("#filter", FilterInput)
        f.add_class("-on")
        f.focus()

    # ----------------------------------------------------------------- modals (hide the image so it can't paint over them)

    def ask(self, screen: ModalScreen, callback) -> None:  # noqa: ANN001
        art = self.query_one("#art")
        art.styles.visibility = "hidden"

        def done(result) -> None:  # noqa: ANN001
            art.styles.visibility = "visible"
            callback(result)

        self.push_screen(screen, done)

    # ----------------------------------------------------------------- library actions

    def action_add(self) -> None:
        def got(url: str | None) -> None:
            if url:
                self.run_worker(self.add_playlist(url), exclusive=False)
        self.ask(Prompt("Add a playlist or folder", "https://www.youtube.com/playlist?list=…",
                        "a playlist / album / video URL, or a folder like ~/Music"), got)

    async def add_playlist(self, url: str) -> None:
        if url.startswith("file://"):
            url = url[7:]
        if is_local_path(url):
            url = str(Path(url).expanduser())
        elif not url.startswith(("http://", "https://")):
            self.notify("That's not a URL or a folder. To look for songs, press g.", severity="warning")
            return
        self.notify("Fetching playlist…", timeout=3)
        try:
            title, tracks = await fetch_playlist(url)
        except YtError as e:
            self.notify(str(e), title="Couldn't add playlist", severity="error", timeout=8)
            return
        idx = self.store.add(title, url)
        self.store.save_cached(url, tracks)
        self.refresh_sidebar()
        self.open_entry(f"pl:{idx}")
        self.notify(f"{title} — {len(tracks)} tracks", title="Added")

    async def reload_playlist(self, idx: int, quiet: bool = False) -> None:
        pl = self.store.playlists[idx]
        if not quiet:
            self.notify("Refreshing…", timeout=2)
        try:
            title, tracks = await fetch_playlist(pl["url"])
        except YtError as e:
            self.show_empty() if self.all_tracks else self.show_empty(f"Couldn't load this playlist.\n\n{e}")
            if not quiet:
                self.notify(str(e), title="Refresh failed", severity="error")
            return
        self.store.save_cached(pl["url"], tracks)
        pl["name"] = title
        self.store.save()
        if self.opened == f"pl:{idx}":
            self.set_tracks(title, tracks)
            self.refresh_sidebar()
        if not quiet:
            self.notify(f"{len(tracks)} tracks", title="Up to date")

    def action_refresh(self) -> None:
        if self.opened and self.opened.startswith("pl:"):
            self.run_worker(self.reload_playlist(int(self.opened[3:])), exclusive=False)

    def action_remove(self) -> None:
        entry = self.opened
        side = self.query_one("#playlists", OptionList)
        if self.focused is side and side.highlighted is not None:
            entry = self.sidebar_ids[side.highlighted]
        if not entry:
            return

        def reopen() -> None:
            self.opened = None
            self.refresh_sidebar()
            if self.store.playlists:
                self.open_entry("pl:0")
            else:
                self.set_tracks("", [])
                self.show_empty()

        if entry == "search":
            self.search_results = None
            reopen()
            return
        if entry == "fav":
            self.notify("Press f on a track to remove it from the favorites.", timeout=4)
            return
        idx = int(entry[3:])
        name = clean(self.store.playlists[idx]["name"])

        def got(yes: bool | None) -> None:
            if yes:
                self.store.remove(idx)
                reopen()

        self.ask(Confirm(f"Remove “{name}” from your library?"), got)

    def action_download(self) -> None:
        tracks = [t for t in self.all_tracks if not t.is_local_file]
        if not tracks:
            self.notify("Nothing to download here (local files are already on disk).", severity="warning")
            return
        if self.dl_status:
            self.notify("A download is already running. Press x to cancel it.", severity="warning")
            return
        name = self.lib_title or "playlist"
        dest = MUSIC_ROOT / safe_name(name)

        def got(choice: str | None) -> None:
            if choice:
                self.run_worker(self.do_download(name, tracks, choice == "zip"), group="dl", exclusive=False)

        self.ask(Choice(f"Download “{name}” ({len(tracks)} tracks)", [
            f"f   folder   {dest}/",
            f"z   zip      {dest}.zip",
            "",
            "Audio is saved as m4a with cover art and tags.",
            "Downloaded tracks play offline automatically.",
        ]), got)

    async def do_download(self, name: str, tracks: list[Track], as_zip: bool) -> None:
        dest = MUSIC_ROOT / safe_name(name)
        existed = dest.exists()
        self.downloader = Downloader()

        def progress(done: int, failed: int, total: int) -> None:
            self.dl_status = f"{done + failed}/{total}"
            self.refresh_lib_title()

        self.dl_status = f"0/{len(tracks)}"
        self.refresh_lib_title()
        self.notify(f"Downloading {len(tracks)} tracks…  (x to cancel)", timeout=4)
        try:
            done, failed = await self.downloader.run(tracks, dest, progress)
            if as_zip:
                self.dl_status = "zipping"
                self.refresh_lib_title()
                zip_path = dest.with_suffix(".zip")
                await asyncio.to_thread(make_zip, dest, zip_path)
                if not existed:
                    await asyncio.to_thread(shutil.rmtree, dest, True)
                where = str(zip_path)
            else:
                where = str(dest)
            msg = f"{done} saved" + (f", {failed} failed" if failed else "")
            self.notify(f"{msg}\n{where}", title="Download finished", timeout=12,
                        severity="warning" if failed else "information")
        except asyncio.CancelledError:
            self.notify("Download cancelled", severity="warning")
            raise
        finally:
            self.dl_status = ""
            self.downloader = None
            self.refresh_lib_title()
            self.offline = await asyncio.to_thread(offline_index)
            self.apply_filter_keep()

    def apply_filter_keep(self) -> None:
        """Refresh the subtitle (offline count) without losing the cursor."""
        ol = self.query_one("#tracks", OptionList)
        hl = ol.highlighted
        self.apply_filter()
        if hl is not None and self.view:
            ol.highlighted = min(hl, len(self.view) - 1)

    def action_cancel_download(self) -> None:
        if self.dl_status:
            self.workers.cancel_group(self, "dl")

    def action_search(self) -> None:
        def got(q: str | None) -> None:
            if q:
                self.store.settings["search_history"] = push(self.store.settings.get("search_history", []), q)
                self.store.save()
                self.run_worker(self.do_search(q), exclusive=False)
        self.ask(Prompt("Search YouTube", "artist, song, album…", "↑ ↓ history",
                        history=self.store.settings.get("search_history", [])), got)

    async def do_search(self, q: str) -> None:
        self.notify(f"Searching “{q}”…", timeout=3)
        try:
            tracks = await search(q)
        except YtError as e:
            self.notify(str(e), title="Search failed", severity="error")
            return
        self.search_results = (f"“{q}”", tracks)
        self.refresh_sidebar()
        self.open_entry("search")
        self.query_one("#tracks").focus()

    def action_radio(self) -> None:
        seed = self.current
        if seed is None:
            ol = self.query_one("#tracks", OptionList)
            i = ol.highlighted
            if i is not None and 0 <= i < len(self.view):
                seed = self.view[i]
        if seed is None:
            self.notify("Play or highlight a track first", severity="warning")
            return
        if seed.is_local_file:
            self.notify("Radio works for YouTube tracks only", severity="warning")
            return
        self.notify(f"Starting radio from “{seed.title}”…", timeout=3)
        self.run_worker(self.do_radio(seed, seed is self.current), exclusive=False)

    async def do_radio(self, seed: Track, was_playing: bool) -> None:
        try:
            tracks = await radio(seed.id)
        except YtError as e:
            self.notify(str(e), title="Radio failed", severity="error")
            return
        self.search_results = (f"radio: {seed.title}", tracks)
        self.refresh_sidebar()
        self.open_entry("search")
        self.query_one("#tracks").focus()
        if was_playing and self.current is not None and self.current.id == seed.id and tracks[0].id == seed.id:
            # The Mix starts with the seed itself: let it finish, the radio carries on after it.
            self.queue.load(tracks, 0, self.shuffle)
            self.queue_src = None
            self.resume = None
            self.run_worker(self.prefetch_next(), group="prefetch", exclusive=True)
            self.notify(f"Radio queued after this track ({len(tracks)} tracks)", timeout=3)
            return
        await self.play_queue(tracks, 0)

    def action_help(self) -> None:
        self.ask(Help(), lambda _: None)

    # ----------------------------------------------------------------- playback

    @on(OptionList.OptionSelected, "#tracks")
    async def _track_selected(self, e: OptionList.OptionSelected) -> None:
        await self.play_queue(self.view, e.option_index)

    async def play_queue(self, tracks: list[Track], start: int, at: float = 0) -> None:
        self.queue.load(tracks, start, self.shuffle)
        src = self.opened
        self.queue_src = self.store.playlists[int(src.split(":")[1])]["url"] if (src or "").startswith("pl:") else None
        self.resume = None
        await self.play_track(self.queue.select(self.queue.pos), at)

    async def play_pos(self, pos: int) -> None:
        await self.play_track(self.queue.select(pos))

    async def play_track(self, track: Track, at: float = 0) -> None:
        self.current = track
        self.position, self.duration, self.loading, self.paused = 0.0, float(track.duration), True, False
        self._shown_sec = -1
        self.art_src = None
        self.update_now_ui()
        self.refresh_rows()
        self.run_worker(self.load_art(track), exclusive=False)
        if self.analyzer:
            self.analyzer.kick()
        local = self.offline.get(track.id)
        self._hls_for = None
        self._direct_for = None
        if local and local.exists():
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
                self.update_now_ui()
                await self.player.play(stream.url, user_agent=stream.user_agent, start=at, title=track.media_title)
            elif self.stream == "hls":
                self._hls_for = track.id
                await self.player.play(track.url, HLS_FORMAT, start=at, title=track.media_title)
            else:
                await self.player.play(track.url, start=at, title=track.media_title)
        self.run_worker(self.prefetch_next(), group="prefetch", exclusive=True)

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

    async def load_art(self, track: Track) -> None:
        img = await get_thumbnail(track.id)
        if self.current is track:
            self.set_art(img)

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
        await self.player.stop()
        self.current = None
        self.paused, self.loading, self.position, self.duration = True, False, 0.0, 0.0
        self.set_art(None)
        self.update_now_ui()
        self.refresh_rows()

    def _cached_hls(self) -> Stream | None:
        """The HLS stream already resolved for the current track, if any."""
        if self.current is None:
            return None
        res = self.resolved.get(self.current.id)
        return res.hls if res is not None else None

    # mpv → app (runs on the app's event loop)
    def _player_event(self, kind: str, name: str, value: object) -> None:
        val = value
        if kind == "prop":
            if name == "time-pos" and value is not None:
                self.position = float(value)
                self.errors_in_a_row = 0
                if self.loading:
                    self.loading = False
                    if self.current is not None and self.store.is_dead(self.current.id):
                        self.store.revive(self.current.id)     # it plays after all
                        self.apply_filter_keep()
                    self.update_now_ui()
                if int(self.position) != self._shown_sec:
                    self._shown_sec = int(self.position)
                    self.update_progress()
            elif name == "duration" and value:
                self.duration = float(value)
                self.update_progress()
            elif name == "pause":
                self.paused = bool(value)
                self.update_now_ui()
                self.refresh_rows()
            elif name == "volume" and value is not None:
                self.volume = float(value)
                self.update_volume()
            elif name == "mute":
                self.muted = bool(value)
                self.update_volume()
        elif kind == "end" and self.current is not None:
            if name == "eof":
                self.run_worker(self.advance(1, auto=True), exclusive=False)
            elif name == "error" and self.stream == "auto" and self._direct_for == self.current.id \
                    and self._hls_for != self.current.id and self._cached_hls() is not None:
                # direct Opus refused: switch to the HLS already resolved, no new yt-dlp call
                hls = self._cached_hls()
                self._hls_for = self.current.id
                self.notify(f"{self.player.why(val) or 'stream failed'} — switching to HLS", timeout=3)
                self.update_now_ui()
                self.run_worker(self.player.play(hls.url, user_agent=hls.user_agent, title=self.current.media_title), exclusive=False)
            elif name == "error" and self._direct_for == self.current.id and self.stream != "auto":
                # a pre-resolved URL failed (expired?): go through the normal, slower path once
                self.resolved.drop(self.current.id)
                self._direct_for = None
                fmt = HLS_FORMAT if self.stream == "hls" else None
                self.run_worker(self.player.play(self.current.url, fmt, title=self.current.media_title), exclusive=False)
            elif name == "error" and self.stream == "auto" and self._hls_for != self.current.id \
                    and not self.current.is_local_file and not is_permanent(self.player.why(val)):
                # direct streams are sometimes refused (HTTP 403) by YouTube: retry once through HLS
                self._hls_for = self.current.id
                self.notify(f"{self.player.why(val) or 'stream failed'} — retrying via HLS", timeout=3)
                self.update_now_ui()
                self.run_worker(self.player.play(self.current.url, HLS_FORMAT, title=self.current.media_title), exclusive=False)
            elif name == "error":
                reason = self.player.why(val)
                if is_permanent(reason):
                    # gone for good: remember it and skip it, without counting it as a failure in a row
                    self.store.mark_dead(self.current.id, reason)
                    self.apply_filter_keep()
                    self.notify(f"“{self.current.title}” is unavailable ({reason}) — skipping", severity="warning")
                    self.run_worker(self.advance(1, auto=True), exclusive=False)
                    return
                self.errors_in_a_row += 1
                why = f" ({reason})" if (reason or val) else ""
                if self.errors_in_a_row >= 3:
                    self.notify(f"Playback keeps failing{why}. Stopped. Press U to check yt-dlp.", severity="error", timeout=10)
                    self.errors_in_a_row = 0
                    self.run_worker(self.stop_playback(), exclusive=False)
                else:
                    self.notify(f"Can't play “{self.current.title}”{why} — skipping", severity="warning")
                    self.run_worker(self.advance(1, auto=True), exclusive=False)

    # ----------------------------------------------------------------- actions

    async def action_toggle(self) -> None:
        if self.current is None:
            ol = self.query_one("#tracks", OptionList)
            if self.view:
                i = ol.highlighted or 0
                r = self.resume
                at = float(r.get("pos", 0)) if r and 0 <= i < len(self.view) and self.view[i].id == r.get("track") else 0
                await self.play_queue(self.view, i, at)
            return
        await self.player.cmd("cycle", "pause")

    async def action_next(self) -> None:
        await self.advance(1)

    async def action_prev(self) -> None:
        if self.position > 4 or self.queue.pos <= 0:
            await self.player.cmd("seek", 0, "absolute")
        else:
            await self.advance(-1)

    async def action_seek(self, secs: int) -> None:
        if self.current:
            await self.player.cmd("seek", secs, "relative")

    async def action_volume(self, delta: int) -> None:
        await self.player.cmd("set_property", "volume", max(0, min(130, self.volume + delta)))

    async def action_mute(self) -> None:
        await self.player.cmd("cycle", "mute")

    def action_shuffle(self) -> None:
        self.shuffle = not self.shuffle
        self.queue.reshuffle(self.shuffle)
        self.update_now_ui()

    def action_update_ytdlp(self) -> None:
        async def go() -> None:
            self.notify("Checking yt-dlp…", timeout=2)
            try:
                _, msg = await ytdlp_update()
            except YtError as e:
                self.notify(str(e), title="yt-dlp", severity="error")
                return
            self.notify(msg, title="yt-dlp", timeout=12)
        self.run_worker(go(), exclusive=False)

    def action_sleep_cycle(self) -> None:
        self.set_sleep(self.sleep.cycle())

    def set_sleep(self, minutes: float) -> None:
        if minutes != self.sleep.minutes_left() or not self.sleep.active:
            self.sleep.start(minutes)
        asyncio.create_task(self._restore_volume())
        self.notify(f"sleep timer: {int(minutes)} min" if minutes else "sleep timer: off", timeout=2)
        self._sleep_shown = -1
        self.update_now_ui()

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
            self.notify("sleep timer: paused", timeout=5)
            self.update_now_ui()
            return
        f = self.sleep.volume_factor()
        if f < 1.0:
            if self._sleep_base is None:
                self._sleep_base = self.volume
            await self.player.cmd("set_property", "volume", self._sleep_base * f)
        mins = self.sleep.minutes_left()
        if mins != self._sleep_shown:
            self._sleep_shown = mins
            self.update_now_ui()

    async def action_normalize(self) -> None:
        self.normalize = not self.normalize
        self.store.settings["normalize"] = self.normalize
        self.store.save()
        await self.player.set_normalize(self.normalize)
        self.notify(f"loudness normalisation: {'on' if self.normalize else 'off'}", timeout=2)

    def action_favorite(self) -> None:
        ol = self.query_one("#tracks", OptionList)
        if self.focused is ol and ol.highlighted is not None and 0 <= ol.highlighted < len(self.view):
            t = self.view[ol.highlighted]
        else:
            t = self.current
        if t is None or t.is_local_file:
            return
        added = self.store.toggle_fav(t)
        self.notify(f"{'★ added to' if added else 'removed from'} favorites: {t.title}", timeout=2)
        hl = ol.highlighted
        self.refresh_sidebar()
        if self.opened == "fav":
            self.open_entry("fav")
            if hl is not None and self.view:
                ol.highlighted = min(hl, len(self.view) - 1)
            elif not self.view:
                self.show_empty("No favorites yet. Press f on a track.")
        else:
            self.apply_filter()
            if hl is not None and self.view:
                ol.highlighted = min(hl, len(self.view) - 1)

    def action_enqueue(self, front: bool = False) -> None:
        ol = self.query_one("#tracks", OptionList)
        i = ol.highlighted
        if i is None or not (0 <= i < len(self.view)):
            return
        t = self.view[i]
        place = self.queue.enqueue(t, front)
        self.notify(f"Up next #{place}: {t.title}", timeout=2)

    def action_show_queue(self) -> None:
        self.ask(UpNext(self.queue), lambda _: None)

    def action_quality(self) -> None:
        self.stream = STREAM_MODES[(STREAM_MODES.index(self.stream) + 1) % len(STREAM_MODES)]
        self.store.settings["stream"] = self.stream
        self.store.save()
        self.notify(f"stream: {STREAM_LABELS[self.stream]} (applies from the next track)", timeout=3)

    def action_repeat(self) -> None:
        self.repeat = {"off": "all", "all": "one", "one": "off"}[self.repeat]
        self.update_now_ui()

    @on(Slider.Changed)
    async def _slider(self, e: Slider.Changed) -> None:
        f = max(0.0, min(1.0, e.fraction))
        if e.slider.id == "progress":
            if e.final and self.current and self.duration:  # seek once, when released
                await self.player.cmd("seek", f * self.duration, "absolute")
        elif e.slider.id == "volume":
            await self.player.cmd("set_property", "volume", round(f * 100))

    # ----------------------------------------------------------------- visualizer

    async def start_visualizer(self) -> None:
        self.analyzer = viz.Analyzer()
        if not await self.analyzer.start():
            self.notify(f"Visualizer unavailable: {self.analyzer.error}", severity="warning", timeout=8)
            self.analyzer = None
        self._vz_panel = self.query_one("#viz", Visualizer)
        self._vz_wide = self.query_one("#vizwide", Visualizer)
        self._box_panel, self._box_wide = self.query_one("#vizbox"), self.query_one("#vizwidebox")
        self.set_interval(1 / 25, self.viz_tick)

    def active_viz(self) -> Visualizer:
        return self._vz_wide if self.viz_place == "wide" else self._vz_panel

    def apply_viz_layout(self) -> None:
        """Show the visualizer where the user wants it (in the player panel, or full width)."""
        off = self.viz_mode == "off"
        self.query_one("#vizbox").set_class(off or self.viz_place == "wide", "-off")
        self.query_one("#vizwidebox").set_class(off or self.viz_place == "panel", "-off")
        self.call_after_refresh(self.fit_art)

    def viz_tick(self) -> None:
        a = self.analyzer
        if a is None:
            return
        playing = self.current is not None and not self.paused
        self._viz_idle = 0 if playing else self._viz_idle + 1
        # Capture and analysis only while there is something to show: music playing (or the bars still falling).
        active = self.viz_mode != "off" and self.current is not None and (playing or self._viz_idle <= 50)
        a.want_link = self.current is not None
        a.set_wanted(active)
        if not active:
            return
        self._viz_frame += 1
        if self.viz_place == "wide" and self._viz_frame % 5 == 4:   # a wide display is heavy to repaint: 20 fps is plenty
            return
        self.beat = a.update_beat() if self.viz_beat else 0.0
        vz = self.active_viz()
        if vz.advance(a, self.viz_mode, self.viz_scheme, self.viz_gain, self.beat if self.viz_beat else 0.0):
            vz.refresh()
        self._pulse_border()

    def _pulse_border(self) -> None:
        """The visualizer's own frame lights up on the beat (it never touches the cover's panel)."""
        level = round(self.beat * 4) / 4 if self.viz_beat else 0.0
        if level == self._pulse_level:
            return
        self._pulse_level = level
        box = self._box_wide if self.viz_place == "wide" else self._box_panel
        box.styles.border = ("round", viz._lerp(P["muted"], P["accent"], level))

    def _viz_apply(self, message: str) -> None:
        for v in self.query(Visualizer):
            v.clear()
        self._pulse_level = None
        self.apply_viz_layout()
        self.store.settings.update(viz_mode=self.viz_mode, viz_color=self.viz_scheme, viz_gain=round(self.viz_gain, 2),
                                   viz_place=self.viz_place, viz_beat=self.viz_beat)
        self.store.save()
        self.notify(message, timeout=1.5)

    def action_viz_mode(self) -> None:
        self.viz_mode = viz.MODES[(viz.MODES.index(self.viz_mode) + 1) % len(viz.MODES)]
        self._viz_apply(f"visualizer: {self.viz_mode}")

    def action_viz_color(self) -> None:
        self.viz_scheme = viz.COLORS[(viz.COLORS.index(self.viz_scheme) + 1) % len(viz.COLORS)]
        self._viz_apply(f"colors: {self.viz_scheme}")

    def action_viz_gain(self, delta: float) -> None:
        self.viz_gain = max(0.3, min(3.0, self.viz_gain + delta))
        self._viz_apply(f"sensitivity: {self.viz_gain:.1f}")

    def action_viz_place(self) -> None:
        self.viz_place = "wide" if self.viz_place == "panel" else "panel"
        if self.viz_mode == "off":
            self.viz_mode = "bars"
        self._viz_apply(f"visualizer: {'full width' if self.viz_place == 'wide' else 'in the player panel'}")

    def action_viz_beat(self) -> None:
        self.viz_beat = not self.viz_beat
        self._viz_apply(f"beat effect: {'on' if self.viz_beat else 'off'}")

    # ----------------------------------------------------------------- desktop integration

    def publish_status(self) -> None:
        t = self.current
        self.control.publish({
            "running": True, "active": t is not None,
            "title": t.title if t else "", "artist": t.channel if t else "",
            "playing": bool(t) and not self.paused, "loading": self.loading,
            "position": int(self.position), "duration": int(self.duration),
            "volume": int(self.volume), "muted": self.muted,
            "shuffle": self.shuffle, "repeat": self.repeat, "cover": self.cover_rev,
            "sleep": self.sleep.minutes_left() if self.sleep.active else 0,
        })

    async def remote_command(self, parts: list[str]) -> None:
        cmd, args = parts[0], parts[1:]
        num = int(float(args[0])) if args else 0
        match cmd:
            case "toggle" | "playpause":
                await self.action_toggle()
            case "play":
                if self.current is None or self.paused:
                    await self.action_toggle()
            case "pause":
                if self.current is not None and not self.paused:
                    await self.action_toggle()
            case "next":
                await self.action_next()
            case "prev" | "previous":
                await self.action_prev()
            case "prevtrack":  # always the previous track (plain `prev` restarts the current one after 4s)
                if self.queue:
                    await self.advance(-1)
            case "seekto":
                if self.current:
                    await self.player.cmd("seek", max(0, num), "absolute")
            case "volumeto":
                await self.player.cmd("set_property", "volume", max(0, min(130, num)))
            case "seek":
                await self.action_seek(num)
            case "volume":
                await self.action_volume(num)
            case "mute":
                await self.action_mute()
            case "shuffle":
                self.action_shuffle()
            case "repeat":
                self.action_repeat()
            case "sleep":      # sleep <minutes>; 0 or no number = off
                self.set_sleep(max(0, num))
            case _:
                raise ValueError(f"unknown command: {cmd}")

    # ----------------------------------------------------------------- now playing UI

    def update_progress(self) -> None:
        frac = self.position / self.duration if self.duration else 0
        right = fmt_time(self.duration) if self.duration else "--:--"
        self.query_one("#progress", Slider).set(frac, fmt_time(self.position), right)
        self.publish_status()

    def update_volume(self) -> None:
        txt = "muted" if self.muted else f"{int(self.volume)}%"
        self.query_one("#volume", Slider).set(self.volume / 100, "vol", txt)
        self.publish_status()

    def update_now_ui(self) -> None:
        t = self.current
        self.query_one("#np-title", Static).update(Text(t.title, overflow="ellipsis", no_wrap=False) if t
                                                   else "Nothing playing")
        sub = ("loading…" if self.loading else t.channel) if t else "pick a track and press enter"
        if t and self._hls_for == t.id:
            sub += "  · HLS"
        if self.sleep.active:
            sub += f"  · sleep {self.sleep.minutes_left()}m"
        self.query_one("#np-artist", Static).update(Text(sub, overflow="ellipsis", no_wrap=True))
        self.query_one("#play", Ctl).update("pause" if (t and not self.paused) else "play")
        self.query_one("#shuffle", Ctl).set_class(self.shuffle, "-on")
        rep = self.query_one("#repeat", Ctl)
        rep.update({"off": "repeat", "all": "repeat all", "one": "repeat one"}[self.repeat])
        rep.set_class(self.repeat != "off", "-on")
        self.update_progress()
        self.update_volume()


def main() -> None:
    resume = "--no-resume" not in sys.argv
    sys.argv[:] = [a for a in sys.argv if a != "--no-resume"]
    if sys.argv[1:2] == ["ctl"]:
        sys.exit(ctl_send(sys.argv[2:]))
    url = sys.argv[1] if len(sys.argv) > 1 else None
    if url in ("-h", "--help"):
        print("usage: pyusic [--no-resume] [playlist-url]\n       pyusic ctl <toggle|next|prev|seek N|volume N|shuffle|repeat|mute>\n\n"
              "A YouTube playlist music player. Press ? inside for keys.\n"
              "--no-resume: start at the top instead of the last track, and forget the saved position.")
        return
    Pyusic(url, resume=resume).run()


if __name__ == "__main__":
    main()
