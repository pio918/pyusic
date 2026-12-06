"""Cover images as PIL objects. UI-side only: the core hands out bytes/URLs (youtube.thumb_bytes)."""
from __future__ import annotations

import asyncio
import io

from PIL import Image, ImageChops

from pyusic.core.youtube import thumb_bytes


def _embedded_cover(path: str) -> Image.Image | None:
    import subprocess
    r = subprocess.run(
        ["ffmpeg", "-v", "quiet", "-i", path, "-an", "-frames:v", "1", "-c:v", "mjpeg", "-f", "image2pipe", "-"],
        capture_output=True, timeout=15,
    )
    if not r.stdout:
        return None
    img = Image.open(io.BytesIO(r.stdout)).convert("RGB")
    side = min(img.size)
    left, top = (img.width - side) // 2, (img.height - side) // 2
    return img.crop((left, top, left + side, top + side))


def _fetch_thumb(video_id: str) -> Image.Image:
    """Best available cover as a centred square (up to 720px)."""
    data = thumb_bytes(video_id, "maxresdefault")
    letterboxed = data is None
    if data is None:
        data = thumb_bytes(video_id, "hqdefault")
    if data is None:
        raise OSError("no thumbnail")
    img = Image.open(io.BytesIO(data)).convert("RGB")
    if letterboxed:  # hqdefault is 4:3 with black bars; strip them
        bbox = ImageChops.difference(img, Image.new("RGB", img.size, (0, 0, 0))).point(
            lambda v: 255 if v > 12 else 0
        ).getbbox()
        if bbox:
            img = img.crop(bbox)
    side = min(img.size)
    left, top = (img.width - side) // 2, (img.height - side) // 2
    return img.crop((left, top, left + side, top + side))


async def get_thumbnail(video_id: str) -> Image.Image | None:
    try:
        if video_id.startswith("local:"):
            return await asyncio.to_thread(_embedded_cover, video_id[6:])
        return await asyncio.to_thread(_fetch_thumb, video_id)
    except Exception:
        return None
