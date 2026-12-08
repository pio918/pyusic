import asyncio

import pytest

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


CID = "UC" + "a" * 22


def listing(*entries, **meta):
    return {"entries": list(entries), **meta}


def test_listing_separates_channels_and_drops_the_unplayable():
    data = listing(
        {"ie_key": "YoutubeTab", "id": CID, "channel_id": CID, "title": "A Channel", "channel_follower_count": 5,
         "thumbnails": [{"url": "//img/a"}]},
        {"ie_key": "Youtube", "id": "v1", "title": "One", "channel": "C", "channel_id": CID, "duration": 10.0,
         "view_count": 7, "timestamp": 100},
        {"ie_key": "Youtube", "id": "v2", "title": "Members", "availability": "subscriber_only"},
        {"ie_key": "Youtube", "id": "v3", "title": "Soon", "live_status": "is_upcoming"},
        {"ie_key": "Youtube", "id": "v4", "title": "[Private video]"},
        None,
    )
    videos, channels = video.parse_listing(data)
    assert [v["id"] for v in videos] == ["v1"] and videos[0]["published"] == 100 and videos[0]["views"] == 7
    assert channels == [{"id": CID, "name": "A Channel", "followers": 5, "avatar": "https://img/a"}]


def test_channel_tab_entries_get_the_channel_and_the_square_avatar():
    data = listing({"id": "v1", "title": "One"}, channel="Name", thumbnails=[
        {"url": "https://banner", "width": 2560, "height": 424}, {"url": "https://face", "width": 900, "height": 900},
        {"url": "https://uncropped"}])
    videos, _ = video.parse_listing(data, "Name", CID)
    assert (videos[0]["channel"], videos[0]["channel_id"]) == ("Name", CID)
    assert video._avatar(data["thumbnails"]) == "https://face"


def test_search_pages(monkeypatch):
    calls = []

    async def fake(url, first, last, lang=""):
        if lang:
            return listing()
        calls.append((url, first, last))
        return listing(*[{"id": f"v{i}", "title": "t"} for i in range(first, min(last, 25) + 1)])

    monkeypatch.setattr(video, "_listing", fake)
    a = asyncio.run(video.search("q", 0, 20))
    b = asyncio.run(video.search("q", a["next"], 20))
    assert calls == [("ytsearch20:q", 1, 20), ("ytsearch40:q", 21, 40)]
    assert a["more"] and len(a["videos"]) == 20 and not b["more"] and len(b["videos"]) == 5


def test_channel_page_refuses_anything_but_an_id():
    with pytest.raises(video.YtError):
        asyncio.run(video.channel_page("../../evil"))


def test_rss_dates():
    xml = ('<feed xmlns="http://www.w3.org/2005/Atom" xmlns:yt="http://www.youtube.com/xml/schemas/2015">'
           "<entry><yt:videoId>v1</yt:videoId><published>1970-01-02T00:00:00+00:00</published></entry>"
           "<entry><yt:videoId>v2</yt:videoId><published>bad</published></entry></feed>")
    assert video.parse_rss(xml) == {"v1": 86400}
    assert video.parse_rss("<nope") == {}


def test_latest_skips_a_broken_channel_and_prefers_exact_dates(monkeypatch):
    async def page(cid, offset, count):
        if cid == "bad":
            raise video.YtError("no")
        return {"videos": [{"id": "v1", "published": 5}, {"id": "v2", "published": 6}]}

    monkeypatch.setattr(video, "channel_page", page)
    monkeypatch.setattr(video, "_fetch_rss", lambda cid: {"v1": 50})
    got = asyncio.run(video.latest(["good", "bad"]))
    assert got == {"good": [{"id": "v1", "published": 50}, {"id": "v2", "published": 6}]}


def test_titles_come_from_the_second_listing(monkeypatch):
    async def fake(url, first, last, lang=""):
        if lang:
            return listing({"id": "v1", "title": "Titolo"})
        return listing({"id": "v1", "title": "Title", "view_count": 9, "timestamp": 5}, {"id": "v2", "title": "Only here"})

    monkeypatch.setattr(video, "_listing", fake)
    for page in (asyncio.run(video.search("q")), asyncio.run(video.channel_page(CID))):
        assert [v["title"] for v in page["videos"]] == ["Titolo", "Only here"]
        assert page["videos"][0]["views"] == 9 and page["videos"][0]["published"] == 5


def test_a_failing_title_listing_is_ignored(monkeypatch):
    async def fake(url, first, last, lang=""):
        if lang:
            raise video.YtError("no")
        return listing({"id": "v1", "title": "Title"})

    monkeypatch.setattr(video, "_listing", fake)
    assert asyncio.run(video.search("q"))["videos"][0]["title"] == "Title"
