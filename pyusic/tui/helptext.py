"""Content of the `?` help dialog. Pure Python: no Textual import."""

from __future__ import annotations

KEY_WIDTH = 12
MAX_KEYS = 11
MAX_DESC = 52

SECTIONS: list[tuple[str, list[tuple[str, str]]]] = [
    ("Playback", [
        ("space", "play / pause"),
        ("n  p", "next / previous track"),
        ("← →", "seek 5s   (shift: 30s)"),
        ("+ -  m", "volume / mute"),
        ("s  r", "shuffle / repeat (off → all → one)"),
    ]),
    ("Queue & favorites", [
        ("e  E", "queue the highlighted track / play it next"),
        ("o", "show / edit the queue"),
        ("f", "toggle ★ Favorites (highlighted or playing)"),
        ("(on start)", "cursor returns to the last track, space resumes"),
    ]),
    ("Sound", [
        ("l", "loudness normalisation (evens out volume)"),
        ("z", "sleep timer: off → 15 → 30 → 60 min"),
        ("", "also: pyusic ctl sleep N"),
        ("Q", "stream: auto (HLS if refused) → Opus → HLS"),
        ("U", "yt-dlp version / how to update it"),
    ]),
    ("Visualizer", [
        ("v  c", "next style / next colors"),
        ("[ ]", "sensitivity"),
        ("w  b", "full width / in the panel;  beat effect on/off"),
    ]),
    ("Library", [
        ("a", "add a YouTube playlist URL or a local folder"),
        ("g  /", "search YouTube / filter the track list"),
        ("R", "start a radio (YouTube Mix) from this track"),
        ("D  x", "download this list (folder or zip) / cancel"),
        ("u  d", "refresh playlist / remove playlist or search"),
        ("tab", "switch between playlists and tracks"),
        ("enter", "open playlist / play track"),
        ("✗", "greyed tracks are unavailable and are skipped"),
    ]),
]

FOOTER = [
    "You can also click the progress bar, volume bar and buttons.",
    "Start with a URL:  [b]pyusic <playlist-url>[/b]",
]


def render_help() -> str:
    """Return the help text as Rich console markup, one line per row."""
    lines: list[str] = []
    for i, (title, rows) in enumerate(SECTIONS):
        if i:
            lines.append("")
        lines.append(f"[b]{title}[/b]")
        for keys, desc in rows:
            lines.append(f"  {keys.ljust(KEY_WIDTH)}{desc}")
    lines.append("")
    lines.extend(FOOTER)
    return "\n".join(lines)
