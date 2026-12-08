"""Video playback: where to get the picture and the sound of a video.

YouTube's direct video URLs carry `spc` and are refused (403), like the direct audio ones, so the way in is HLS.
Its master playlist offers every quality as a variant and the audio as a separate rendition: a player that reads it
(ExoPlayer) gets one URL, picks the quality, and plays "audio only" by not selecting the video track. A player that
prefers explicit streams (mpv) takes one video playlist plus the audio one."""
from __future__ import annotations

import asyncio
import json
import re
import urllib.request
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from datetime import datetime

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
    channel_id: str = ""
    published: int = 0              # upload time (epoch seconds), 0 if unknown
    views: int = 0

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
        channel_id=str(data.get("channel_id") or ""),
        published=int(data.get("timestamp") or 0),
        views=int(data.get("view_count") or 0),
    )


CHANNEL_ID = re.compile(r"UC[\w-]{22}")
_HIDDEN = {"subscriber_only", "premium_only", "needs_auth", "private"}      # members' videos and the like: unplayable
_RSS = "https://www.youtube.com/feeds/videos.xml?channel_id="
# Listings are read in English, the only way yt-dlp gets dates and counts right; but then YouTube translates some
# titles into English, so a second listing in this language supplies them.
TITLE_LANG = "it"


def _avatar(thumbnails) -> str:
    """The channel's picture among its thumbnails (the square ones; the banners are wide)."""
    square = [t for t in thumbnails or [] if t.get("url") and t.get("width") and t.get("width") == t.get("height")]
    if not square:
        square = [t for t in thumbnails or [] if t.get("url") and not t.get("width")]      # search results: no sizes
    url = str(square[-1]["url"]) if square else ""
    return "https:" + url if url.startswith("//") else url


def parse_listing(data: dict, channel: str = "", channel_id: str = "") -> tuple[list[dict], list[dict]]:
    """(videos, channels) of a flat `yt-dlp -J` listing. A channel's own tab does not repeat the channel on every
    entry, so `channel` and `channel_id` fill it in."""
    videos: list[dict] = []
    channels: list[dict] = []
    for e in (data or {}).get("entries") or []:
        if not e or not e.get("id"):
            continue
        title = yt.clean(str(e.get("title") or "").strip())
        if not title or title in ("[Private video]", "[Deleted video]"):
            continue
        cid = str(e.get("channel_id") or channel_id)
        if e.get("ie_key") == "YoutubeTab":
            if CHANNEL_ID.fullmatch(cid):
                channels.append({"id": cid, "name": title, "followers": int(e.get("channel_follower_count") or 0),
                                 "avatar": _avatar(e.get("thumbnails"))})
            continue
        if e.get("availability") in _HIDDEN or e.get("live_status") == "is_upcoming":
            continue
        videos.append({"id": str(e["id"]), "title": title,
                       "channel": yt.clean(str(e.get("channel") or e.get("uploader") or channel)),
                       "channel_id": cid if CHANNEL_ID.fullmatch(cid) else "",
                       "duration": int(e.get("duration") or 0), "views": int(e.get("view_count") or 0),
                       "published": int(e.get("timestamp") or 0), "live": e.get("live_status") == "is_live"})
    return videos, channels


async def _listing(url: str, first: int, last: int, lang: str = "") -> dict:
    """Entries `first`..`last` (from 1) of a listing, with their approximate publication dates (English only: with
    `lang` the dates are lost and the counts are wrong)."""
    if yt._extractor is not None:
        args = {"youtube": {"lang": [lang]}} if lang else {"youtubetab": {"approximate_date": ["1"]}}
        extra = {"playliststart": first, "extractor_args": args}
        try:
            data = await asyncio.to_thread(yt._extractor, url, True, last, extra)
        except Exception as e:  # noqa: BLE001
            raise YtError(str(e)[:300]) from None
    else:
        proc = await asyncio.create_subprocess_exec(
            "yt-dlp", "--no-warnings", "--ignore-errors", "-J", "--flat-playlist", "--playlist-start", str(first),
            "--playlist-end", str(last), "--extractor-args", f"youtube:lang={lang}" if lang else "youtubetab:approximate_date", url,
            stdin=asyncio.subprocess.DEVNULL, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE)
        out, err = await proc.communicate()
        try:
            data = json.loads(out)
        except ValueError:
            lines = err.decode(errors="replace").strip().splitlines()
            raise YtError(lines[-1] if lines else "yt-dlp returned nothing") from None
    if not isinstance(data, dict):
        raise YtError("nothing found")
    return data


async def _titles(url: str, first: int, last: int) -> dict[str, str]:
    """video id -> title in TITLE_LANG. Empty if it cannot be read: the English listing is still good."""
    try:
        data = await _listing(url, first, last, TITLE_LANG)
    except YtError:
        return {}
    return {str(e["id"]): yt.clean(str(e["title"]).strip()) for e in data.get("entries") or []
            if e and e.get("id") and str(e.get("title") or "").strip()}


async def search(query: str, offset: int = 0, count: int = 20) -> dict:
    """YouTube's own order: here the user looks for a video, not for the one right version of a song.
    {videos, channels, more, next}: `next` is the offset of the following page."""
    # the two languages rank a little differently: ask for some more titles than the page holds
    wide = offset + count + 10
    data, titles = await asyncio.gather(_listing(f"ytsearch{offset + count}:{query}", offset + 1, offset + count),
                                        _titles(f"ytsearch{wide}:{query}", 1, wide))
    videos, channels = parse_listing(data)
    videos = [{**v, "title": titles.get(v["id"], v["title"])} for v in videos]
    if offset == 0 and not videos and not channels:
        raise YtError("No results")
    got = len([e for e in data.get("entries") or [] if e])
    return {"videos": videos, "channels": channels, "more": got >= count, "next": offset + count}


async def channel_page(channel_id: str, offset: int = 0, count: int = 20) -> dict:
    """The channel's latest videos (its "Videos" tab): {channel, videos, more, next}."""
    if not CHANNEL_ID.fullmatch(channel_id):
        raise YtError("not a channel")
    url = f"https://www.youtube.com/channel/{channel_id}/videos"
    data, titles = await asyncio.gather(_listing(url, offset + 1, offset + count), _titles(url, offset + 1, offset + count))
    name = yt.clean(str(data.get("channel") or data.get("uploader") or ""))
    videos, _ = parse_listing(data, name, channel_id)
    videos = [{**v, "title": titles.get(v["id"], v["title"])} for v in videos]
    got = len([e for e in data.get("entries") or [] if e])
    return {"channel": {"id": channel_id, "name": name, "avatar": _avatar(data.get("thumbnails")),
                        "followers": int(data.get("channel_follower_count") or 0)},
            "videos": videos, "more": got >= count, "next": offset + count}


def parse_rss(text: str) -> dict[str, int]:
    """video id -> exact publication time, from a channel's feed (its latest 15)."""
    ns = {"a": "http://www.w3.org/2005/Atom", "yt": "http://www.youtube.com/xml/schemas/2015"}
    out: dict[str, int] = {}
    try:
        root = ET.fromstring(text)
    except ET.ParseError:
        return out
    for entry in root.findall("a:entry", ns):
        vid, when = entry.findtext("yt:videoId", "", ns), entry.findtext("a:published", "", ns)
        try:
            out[vid] = int(datetime.fromisoformat(when).timestamp())
        except ValueError:
            continue
    return out


def _fetch_rss(channel_id: str) -> dict[str, int]:
    try:
        with urllib.request.urlopen(_RSS + channel_id, timeout=10) as r:      # noqa: S310 - fixed https host
            return parse_rss(r.read(500_000).decode(errors="replace"))
    except Exception:  # noqa: BLE001 - only sharpens the dates
        return {}


async def latest(channel_ids: list[str], per_channel: int = 8) -> dict[str, list[dict]]:
    """The newest videos of each channel, with exact dates where the feed has them. A channel that cannot be read
    is simply absent from the answer."""
    gate = asyncio.Semaphore(4)

    async def one(cid: str):
        async with gate:
            try:
                page, dates = await asyncio.gather(channel_page(cid, 0, per_channel), asyncio.to_thread(_fetch_rss, cid))
            except YtError:
                return cid, None
        return cid, [{**v, "published": dates.get(v["id"], v["published"])} for v in page["videos"]]

    return {cid: videos for cid, videos in await asyncio.gather(*(one(c) for c in channel_ids)) if videos is not None}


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
