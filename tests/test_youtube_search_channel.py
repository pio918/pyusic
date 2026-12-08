from pyusic.core import youtube as yt


def test_a_channel_result_is_not_a_song():
    data = {"entries": [
        {"ie_key": "YoutubeTab", "id": "UC" + "a" * 22, "title": "Artist", "channel": "Artist", "channel_url": "https://x/c"},
        {"ie_key": "Youtube", "id": "v1", "title": "Song", "channel": "Artist", "duration": 100},
    ]}
    assert [t.id for t, _, _ in yt._entries(data)] == ["v1"]
