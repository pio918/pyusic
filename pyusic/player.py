"""Thin asyncio wrapper around an mpv process controlled over its JSON IPC socket."""
from __future__ import annotations

import asyncio
import json
import re
import os
import shutil
from collections import deque
from pathlib import Path
from typing import Callable

from .viz import MPV_CLIENT, die_with_parent

MPRIS = "/usr/lib/mpv-mpris/mpris.so"
NORMALIZE_AF = "lavfi=[loudnorm=I=-16:TP=-1.5:LRA=11]"
PROPS = ["time-pos", "duration", "pause", "volume", "mute"]


def quote(value: str) -> str:
    """mpv's length-prefixed value syntax for option lists (%n%value). n counts BYTES, not characters."""
    return f"%{len(value.encode())}%{value}"


class PlayerError(Exception):
    pass


PRIVATE = "private, or needs a login"
REGION = "blocked in your region"
AGE = "age-restricted"
UNAVAILABLE = "video unavailable"

# reasons that will not go away by retrying: the track is dead (see is_permanent)
PERMANENT = (PRIVATE, UNAVAILABLE, REGION, AGE)

# (pattern, short explanation) - first match wins; matched against mpv's error log
_REASONS = [
    # mpv logs the ffmpeg 403 below 'error' level; the failed open of a googlevideo URL is what we see
    (r"\b403\b|forbidden|failed to open https?://[^\s]*googlevideo", "YouTube refused the stream (403)"),
    (r"private video|sign in|login required|members-only", PRIVATE),
    (r"available in your country|in your country|geo.?restrict|region", REGION),
    (r"age.?restrict|confirm your age", AGE),
    (r"video (is )?unavailable|has been removed|no longer available|does not exist|\b404\b", UNAVAILABLE),
    (r"could not resolve|network is unreachable|timed out|connection (refused|reset)|temporary failure", "network problem"),
    (r"requested format is not available|no video or audio streams", "no playable audio format"),
]


def is_permanent(reason: str) -> bool:
    """True when `reason` (from describe_error) means the track will never play here."""
    return reason in PERMANENT


def describe_error(lines: list[str], file_error: object = None) -> str:
    """Turn mpv's error log into a short human reason ('' if there is nothing to say)."""
    text = "\n".join(lines)
    for pattern, reason in _REASONS:
        if re.search(pattern, text, re.I):
            return reason
    last = next((l for l in lines if l.startswith("ERROR:")), "") \
        or next((l for l in reversed(lines) if l.strip()), "")
    last = re.sub(r"^(ERROR:\s*)?(\[[^\]]+\]\s*)*", "", last.strip())
    return (last or str(file_error or ""))[:90]


class Player:
    """on_event(kind, name, value): kind is 'prop' or 'end' (name = reason)."""

    def __init__(self, on_event: Callable[[str, str, object], None], volume: int = 70) -> None:
        self.on_event = on_event
        self.volume = volume
        self.proc: asyncio.subprocess.Process | None = None
        self._writer: asyncio.StreamWriter | None = None
        self._task: asyncio.Task | None = None
        self.errors: deque[str] = deque(maxlen=12)   # mpv's recent error-level log lines
        runtime = os.environ.get("XDG_RUNTIME_DIR") or "/tmp"
        self.sock = Path(runtime) / f"pyusic-{os.getpid()}.sock"

    async def start(self) -> None:
        if not shutil.which("mpv"):
            raise PlayerError("mpv is not installed")
        args = [
            "mpv", "--idle=yes", "--no-video", "--no-terminal", "--force-window=no",
            "--ytdl-format=bestaudio/best", "--audio-display=no", "--cache=yes",
            "--demuxer-max-bytes=50MiB", f"--volume={self.volume}",
            "--force-media-title=pyusic", f"--input-ipc-server={self.sock}",
            f"--audio-client-name={MPV_CLIENT}",  # a stable name, so the visualizer can find our audio
        ]
        if Path(MPRIS).exists():  # enables media keys / playerctl
            args.append(f"--script={MPRIS}")
        self.proc = await asyncio.create_subprocess_exec(
            *args, stdin=asyncio.subprocess.DEVNULL,
            stdout=asyncio.subprocess.DEVNULL, stderr=asyncio.subprocess.DEVNULL,
            preexec_fn=die_with_parent,
        )
        reader = None
        for _ in range(60):
            try:
                reader, self._writer = await asyncio.open_unix_connection(str(self.sock))
                break
            except (FileNotFoundError, ConnectionRefusedError):
                await asyncio.sleep(0.1)
        if reader is None:
            raise PlayerError("could not connect to mpv")
        self._task = asyncio.create_task(self._read(reader))
        for i, prop in enumerate(PROPS, 1):
            await self.cmd("observe_property", i, prop)
        await self.cmd("request_log_messages", "error")

    async def _read(self, reader: asyncio.StreamReader) -> None:
        while line := await reader.readline():
            try:
                ev = json.loads(line)
            except ValueError:
                continue
            kind = ev.get("event")
            if kind == "property-change":
                self.on_event("prop", ev["name"], ev.get("data"))
            elif kind == "log-message":
                self.errors.append(ev.get("text", "").strip())
            elif kind == "end-file":
                self.on_event("end", ev.get("reason", ""), ev.get("file_error"))

    async def cmd(self, *args) -> None:
        if self._writer and not self._writer.is_closing():
            self._writer.write(json.dumps({"command": list(args)}).encode() + b"\n")
            await self._writer.drain()

    async def set_normalize(self, on: bool) -> None:
        """EBU R128 loudness normalisation: YouTube uploads differ a lot in level."""
        await self.cmd("set_property", "af", NORMALIZE_AF if on else "")

    def why(self, file_error: object = None) -> str:
        return describe_error(list(self.errors), file_error)

    async def play(self, url: str, ytdl_format: str | None = None, user_agent: str | None = None,
                   start: float = 0, title: str | None = None) -> None:
        """Load `url` replacing the current file. Per-file options use mpv's loadfile syntax
        (>= 0.38); values containing commas are length-prefixed (%n%value)."""
        self.errors.clear()
        opts: list[str] = []
        if user_agent:   # an already-resolved direct URL: skip the (slow) ytdl hook
            opts += ["ytdl=no", f"user-agent={quote(user_agent)}"]
        elif ytdl_format:
            opts.append(f"ytdl-format={quote(ytdl_format)}")
        if start > 1:
            opts.append(f"start={start:.1f}")
        if title:        # shown by MPRIS clients; otherwise they get "pyusic" (see --force-media-title above)
            opts.append(f"force-media-title={quote(title)}")
        if opts:
            await self.cmd("loadfile", url, "replace", -1, ",".join(opts))
        else:
            await self.cmd("loadfile", url, "replace")
        await self.cmd("set_property", "pause", False)

    async def stop(self) -> None:
        await self.cmd("stop")

    async def close(self) -> None:
        if self._task:
            self._task.cancel()
        if self._writer:
            self._writer.close()
        if self.proc and self.proc.returncode is None:
            self.proc.terminate()
            try:
                await asyncio.wait_for(self.proc.wait(), 2)
            except asyncio.TimeoutError:
                self.proc.kill()
        self.sock.unlink(missing_ok=True)
