"""Shared fixtures for the UI tests: an offline, sandboxed Pyusic app.

Everything that would touch the user's machine is redirected or stubbed here:
  * config / cache / music folders and the runtime dir (control socket, status.json) live in tmp_path;
  * no mpv process is started: Player.start/cmd/play/stop/... are replaced on the class and record;
  * no visualizer (pw-cat / pw-link): Pyusic.start_visualizer is a no-op;
  * no network: yt-dlp based functions raise AssertionError("network") unless a test replaces them.
    The thumbnail fetch returns None instead, because every track start asks for a cover.
"""
from __future__ import annotations

from dataclasses import dataclass, field

import pytest

import pyusic.tui.app as appmod
import pyusic.core.session as sessmod
import pyusic.linux.control as control
import pyusic.core.youtube as yt
from pyusic.linux.player import Player

async def _no_network(*args, **kwargs):
    raise AssertionError(f"network call in a UI test: {args[:1]!r}")


@dataclass
class Play:
    url: str
    ytdl_format: str | None = None
    user_agent: str | None = None
    start: float = 0
    title: str | None = None


@dataclass
class Sandbox:
    """What a test gets from `app_factory`: a fresh Pyusic factory plus the recorded player activity."""
    plays: list[Play] = field(default_factory=list)
    cmds: list[tuple] = field(default_factory=list)
    stops: int = 0

    def make(self, **kwargs) -> appmod.Pyusic:
        return appmod.Pyusic(**kwargs)

    def play_urls(self) -> list[str]:
        return [p.url for p in self.plays]

    def volume_cmds(self) -> list[float]:
        return [c[2] for c in self.cmds if c[:2] == ("set_property", "volume")]


@pytest.fixture
def app_factory(tmp_path, monkeypatch) -> Sandbox:
    box = Sandbox()

    # (1) library files: Store reads these module constants at call time
    cfg, cache, music = tmp_path / "cfg", tmp_path / "cache", tmp_path / "music"
    monkeypatch.setattr(yt, "CONFIG_DIR", cfg)
    monkeypatch.setattr(yt, "CACHE_DIR", cache)
    monkeypatch.setattr(yt, "MUSIC_ROOT", music)
    monkeypatch.setenv("XDG_CONFIG_HOME", str(tmp_path / "xdg-config"))
    monkeypatch.setenv("XDG_CACHE_HOME", str(tmp_path / "xdg-cache"))
    monkeypatch.setenv("XDG_MUSIC_DIR", str(music))

    # (2) the control socket, status.json and the cover images: all under tmp_path.
    # The socket path must stay short (AF_UNIX limit ~108 bytes), hence the short folder name.
    runtime = tmp_path / "rt"
    monkeypatch.setenv("XDG_RUNTIME_DIR", str(runtime))
    monkeypatch.setattr(control, "RUN_DIR", runtime / "pyusic")
    monkeypatch.setattr(control, "STATUS", runtime / "pyusic" / "status.json")
    monkeypatch.setattr(control, "SOCK", runtime / "pyusic" / "control.sock")

    # (3) mpv: no process, every command is recorded instead
    async def _start(self):
        return None

    async def _cmd(self, *args):
        box.cmds.append(args)

    async def _play(self, url, ytdl_format=None, user_agent=None, start=0, title=None):
        box.plays.append(Play(url, ytdl_format, user_agent, start, title))

    async def _stop(self):
        box.stops += 1

    async def _noop(self, *args, **kwargs):
        return None

    monkeypatch.setattr(Player, "start", _start)
    monkeypatch.setattr(Player, "cmd", _cmd)
    monkeypatch.setattr(Player, "play", _play)
    monkeypatch.setattr(Player, "stop", _stop)
    monkeypatch.setattr(Player, "set_normalize", _noop)
    monkeypatch.setattr(Player, "close", _noop)

    # (4) the visualizer would start pw-cat / pw-link
    async def _no_visualizer(self):
        self.analyzer = None

    monkeypatch.setattr(appmod.Pyusic, "start_visualizer", _no_visualizer)

    # (5) network: fail loudly by default; a test that needs one replaces it on appmod
    monkeypatch.setattr(sessmod, "resolve", _no_network)
    monkeypatch.setattr(appmod, "radio", _no_network)
    monkeypatch.setattr(appmod, "search", _no_network)
    monkeypatch.setattr(appmod, "ytdlp_update", _no_network)
    monkeypatch.setattr(appmod, "fetch_playlist", _no_network)

    async def _no_thumbnail(video_id):
        return None

    monkeypatch.setattr(appmod, "get_thumbnail", _no_thumbnail)
    monkeypatch.setattr(appmod, "offline_index", lambda: {})   # never look in the real Music folder
    return box
