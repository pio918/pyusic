#!/usr/bin/env python3
"""Prototype: play a YouTube video in an mpv window, picture and sound from the core's HLS playlists.

    tools/video-proto.py <video id or URL> [--height 720] [--audio-only] [mpv options...]"""
import argparse
import asyncio
import os
import re
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from pyusic.core import video  # noqa: E402


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("video")
    ap.add_argument("--height", type=int, default=720)
    ap.add_argument("--audio-only", action="store_true")
    args, extra = ap.parse_known_args()
    m = re.search(r"(?:v=|youtu\.be/|shorts/|live/)([\w-]{11})", args.video)
    start = time.monotonic()
    v = asyncio.run(video.resolve(m.group(1) if m else args.video))
    print(f"resolved in {time.monotonic() - start:.1f}s: {v.title} - {v.channel} {v.heights}", flush=True)
    cmd = ["mpv", "--ytdl=no", f"--user-agent={v.user_agent}", f"--force-media-title={v.title}",
           "--demuxer-lavf-o=http_persistent=0"]       # YouTube drops reused connections: one warning per segment
    if args.audio_only:
        cmd += ["--no-video", v.audio_url or v.master_url]
    else:
        cmd += [v.best(args.height)] + ([f"--audio-file={v.audio_url}"] if v.audio_url else [])
    os.execvp("mpv", cmd + extra)


if __name__ == "__main__":
    main()
