"""Why a track would not play: turns mpv's error log into a short reason. No dependencies (used by the core)."""
from __future__ import annotations

import re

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
