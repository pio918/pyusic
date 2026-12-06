from pyusic.linux.player import describe_error, quote


def test_403():
    assert "403" in describe_error(["[ffmpeg] https: HTTP error 403 Forbidden"])


def test_private_and_region_and_unavailable():
    assert "private" in describe_error(["ERROR: [youtube] x: Private video. Sign in if you've been granted access"])
    assert "region" in describe_error(["ERROR: [youtube] x: The uploader has not made this video available in your country"])
    assert "unavailable" in describe_error(["ERROR: [youtube] x: Video unavailable"])


def test_network():
    assert "network" in describe_error(["Could not resolve host: rr1.googlevideo.com"])


def test_unknown_falls_back_to_last_line_stripped():
    assert describe_error(["noise", "ERROR: [youtube] abc: something odd"]) == "abc: something odd"


def test_empty_uses_file_error_or_blank():
    assert describe_error([], "loading failed") == "loading failed"
    assert describe_error([]) == ""


def test_googlevideo_open_failure_is_the_403_case():
    assert "refused" in describe_error([
        "Failed to open https://rr2---sn-x.googlevideo.com/videoplayback?expire=1",
        "No video or audio streams selected."])


def test_this_video_is_unavailable_and_prefers_ytdlp_error_line():
    assert "unavailable" in describe_error(["ERROR: [youtube] a: This video is unavailable", "Failed to recognize file format."])
    assert describe_error(["ERROR: [youtube] a: weird", "Failed to recognize file format."]) == "a: weird"


def test_quote_counts_bytes_not_characters():
    assert quote("abc") == "%3%abc"
    assert quote("a·b") == "%4%a·b"      # '·' is 2 bytes in UTF-8
    assert quote("") == "%0%"


def test_permanent_reasons_are_the_dead_track_ones():
    from pyusic.linux.player import PERMANENT, is_permanent
    assert PERMANENT == ("private, or needs a login", "video unavailable",
                         "blocked in your region", "age-restricted")
    for line in ["ERROR: [youtube] x: Private video", "ERROR: [youtube] x: Video unavailable",
                 "ERROR: [youtube] x: The uploader has not made this video available in your country",
                 "ERROR: [youtube] x: Sign in to confirm your age"]:
        assert is_permanent(describe_error([line])), line


def test_transient_reasons_are_not_permanent():
    from pyusic.linux.player import is_permanent
    for lines in [["[ffmpeg] https: HTTP error 403 Forbidden"],
                  ["Could not resolve host: rr1.googlevideo.com"],
                  ["Failed to recognize file format.", "Requested format is not available."],
                  ["ERROR: [youtube] abc: something odd"]]:
        assert not is_permanent(describe_error(lines)), lines
    assert not is_permanent("")
