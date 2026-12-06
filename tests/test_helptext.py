from rich.text import Text

from pyusic.tui.helptext import MAX_DESC, MAX_KEYS, SECTIONS, render_help

MAX_LINE_CELLS = 68


def test_every_line_fits_width():
    for line in render_help().splitlines():
        assert Text.from_markup(line).cell_len <= MAX_LINE_CELLS, line


def test_key_words_present():
    text = render_help().lower()
    for word in ["space", "shuffle", "queue", "Favorites", "sleep", "loudness",
                 "Opus", "yt-dlp", "visualizer", "playlist", "filter", "download",
                 "refresh", "remove", "tab"]:
        assert word.lower() in text, word


def test_sections_lengths():
    for title, rows in SECTIONS:
        for keys, desc in rows:
            assert len(keys) <= MAX_KEYS, keys
            assert len(desc) <= MAX_DESC, desc
