"""Video playback: where to get the picture and the sound of a video.

YouTube's direct video URLs carry `spc` and are refused (403), like the direct audio ones, so the way in is HLS.
Its master playlist offers every quality as a variant and the audio as a separate rendition: a player that reads it
(ExoPlayer) gets one URL, picks the quality, and plays "audio only" by not selecting the video track. A player that
prefers explicit streams (mpv) takes one video playlist plus the audio one."""
from __future__ import annotations

import asyncio
import json
from dataclasses import dataclass

from . import youtube as yt
from .youtube import Track, YtError


@dataclass
class Video:
    master_url: str                 # HLS master playlist
    user_agent: str
    variants: dict[int, str]        # height -> video-only HLS playlist (H.264 when offered: decoded in hardware)
    audio_url: str                  # audio-only HLS playlist, "" if none
    title: str = ""
    channel: str = ""
    duration: int = 0

    @property
    def heights(self) -> list[int]:
        return sorted(self.variants)

    def best(self, max_height: int) -> str:
        """The best video playlist not taller than `max_height`, or the smallest one if all are taller."""
        fitting = [h for h in self.heights if h <= max_height]
        return self.variants[fitting[-1] if fitting else self.heights[0]]


def pick_video(data: dict) -> Video | None:
    """Video playlists from `yt-dlp -J` output (no -f), or None if it has no HLS video."""
    if not isinstance(data, dict):
        return None
    formats = [f for f in data.get("formats") or []
               if str(f.get("protocol") or "").startswith("m3u8") and str(f.get("url") or "").startswith("http")]
    pictures = [f for f in formats if f.get("vcodec") not in (None, "none") and f.get("height")
                and str(f.get("manifest_url") or "").startswith("http")]
    if not pictures:
        return None
    master = pictures[-1]["manifest_url"]          # yt-dlp lists the best last
    variants: dict[int, tuple[bool, str]] = {}
    for f in pictures:
        h264 = str(f["vcodec"]).startswith("avc1")
        h = int(f["height"])
        if h not in variants or h264 >= variants[h][0]:
            variants[h] = (h264, f["url"])
    sounds = [f for f in formats if f.get("vcodec") == "none"]
    return Video(
        master_url=master,
        user_agent=(pictures[-1].get("http_headers") or {}).get("User-Agent", ""),
        variants={h: url for h, (_, url) in variants.items()},
        audio_url=sounds[-1]["url"] if sounds else "",
        title=str(data.get("title") or ""),
        channel=str(data.get("channel") or data.get("uploader") or ""),
        duration=int(data.get("duration") or 0),
    )


async def search(query: str, n: int = 25) -> list[dict]:
    """YouTube's own order: here the user looks for a video, not for the one right version of a song."""
    entries = yt._entries(await yt._ytdlp_json(f"ytsearch{n}:{query}"))
    if not entries:
        raise YtError("No results")
    return [{"id": t.id, "title": t.title, "channel": t.channel, "duration": t.duration, "views": views}
            for t, _, views in entries]


async def resolve(video_id: str) -> Video:
    """Raises YtError with the reason when the video cannot be played."""
    url = Track(id=video_id, title="").url
    try:
        if yt._extractor is not None:
            data = await asyncio.to_thread(yt._extractor, url, False, None)
        else:
            proc = await asyncio.create_subprocess_exec(
                "yt-dlp", "--no-warnings", "--no-playlist", "-J", url,
                stdin=asyncio.subprocess.DEVNULL, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE)
            out, err = await proc.communicate()
            if not out.strip():
                raise YtError(err.decode(errors="replace").strip().splitlines()[-1] if err.strip() else "")
            data = json.loads(out)
        video = pick_video(data)
    except YtError:
        raise
    except Exception as e:  # noqa: BLE001
        raise YtError(str(e)[:300]) from None
    if video is None:
        raise YtError("no playable video stream")
    return video
