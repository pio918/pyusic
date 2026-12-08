from pyusic.core import video


def fmt(proto="m3u8_native", vcodec="avc1.4D401F", height=720, url="https://x/v720", master="https://x/master", **kw):
    return {"protocol": proto, "vcodec": vcodec, "height": height, "url": url, "manifest_url": master,
            "http_headers": {"User-Agent": "UA"}, **kw}


AUDIO = fmt(vcodec="none", height=None, url="https://x/audio")


def test_picks_hls_master_variants_and_audio():
    data = {"title": "T", "channel": "C", "duration": 61.0, "formats": [
        fmt(proto="https", url="https://x/direct", master=None),        # direct URLs are refused: ignored
        AUDIO,
        fmt(height=360, url="https://x/v360"),
        fmt(height=720, url="https://x/v720"),
        fmt(vcodec="vp09.00.31.08", height=720, url="https://x/vp9"),   # H.264 wins at the same height
    ]}
    v = video.pick_video(data)
    assert (v.master_url, v.audio_url, v.user_agent) == ("https://x/master", "https://x/audio", "UA")
    assert v.variants == {360: "https://x/v360", 720: "https://x/v720"}
    assert (v.title, v.channel, v.duration, v.heights) == ("T", "C", 61, [360, 720])


def test_best_respects_the_height_limit():
    v = video.pick_video({"formats": [fmt(height=360, url="https://x/v360"), fmt(height=1080, url="https://x/v1080")]})
    assert v.best(720) == "https://x/v360"
    assert v.best(2160) == "https://x/v1080"
    assert v.best(144) == "https://x/v360"          # all taller: the smallest


def test_other_codec_is_used_when_there_is_no_h264():
    v = video.pick_video({"formats": [fmt(vcodec="vp09.00.31.08", url="https://x/vp9")]})
    assert v.variants == {720: "https://x/vp9"} and v.audio_url == ""


def test_no_hls_video():
    assert video.pick_video(None) is None
    assert video.pick_video({"formats": [AUDIO, fmt(proto="https")]}) is None
