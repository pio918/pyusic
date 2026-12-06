import json

import pytest

from pyusic.core import api, spotify as sp
from pyusic.core.youtube import Track


def _page(tracks, title="Mix", extra=None):
    data = {"props": {"pageProps": {"state": {"data": {"entity": {"type": "playlist", "title": title, "trackList": tracks, **(extra or {})}}}}}}
    return '<html><script id="__NEXT_DATA__" type="application/json">' + json.dumps(data) + "</script></html>"


def test_parse_url_variants():
    assert sp.parse_url("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc") == ("playlist", "37i9dQZF1DXcBWIGoYBM5M")
    assert sp.parse_url("https://open.spotify.com/intl-it/album/4aawyAB9vmqN3uQ7FjRGTy") == ("album", "4aawyAB9vmqN3uQ7FjRGTy")
    assert sp.parse_url("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M") == ("playlist", "37i9dQZF1DXcBWIGoYBM5M")
    assert sp.parse_url("https://www.youtube.com/playlist?list=PLabc") is None
    assert sp.parse_url("https://open.spotify.com/track/4aawyAB9vmqN3uQ7FjRGTy") is None


def test_parse_embed():
    html = _page([{"title": "DtMF", "subtitle": "Bad Bunny", "duration": 237117}, {"title": "", "subtitle": "x"},
                  {"title": "Housewife", "subtitle": "Tate McRae, Other", "duration": 208810}])
    got = sp.parse_embed(html, "playlist", "x")
    assert got.name == "Mix" and [t.title for t in got.tracks] == ["DtMF", "Housewife"]
    assert got.tracks[0].seconds == 237 and got.tracks[1].query == "Tate McRae Housewife"


def test_parse_embed_bad_pages():
    with pytest.raises(ValueError):
        sp.parse_embed("<html>nothing</html>", "playlist", "x")
    with pytest.raises(ValueError):
        sp.parse_embed('<script id="__NEXT_DATA__">{"a": 1}</script>', "playlist", "x")


def test_pick_prefers_matching_length():
    want = sp.SpotifyTrack("Creep", "Radiohead", 238)
    live = Track("a", "Creep (Live)", "Radiohead", 431)
    studio = Track("b", "Radiohead - Creep", "Radiohead", 237)
    assert sp.pick(want, [live, studio]) == (studio, True)
    assert sp.pick(want, [live]) == (live, False)
    assert sp.pick(want, []) == (None, False)
    assert sp.pick(sp.SpotifyTrack("Creep", "Radiohead", 0), [live]) == (live, True)


def test_import_end_to_end(monkeypatch, tmp_path):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "c"), str(tmp_path / "k"))
    data = sp.SpotifyList("playlist", "x", "Mix", [sp.SpotifyTrack("A", "Art", 200), sp.SpotifyTrack("B", "Art", 100), sp.SpotifyTrack("C", "Art", 50)])
    monkeypatch.setattr(sp, "fetch", lambda kind, ident: data)

    async def fake_search(q, n=30, canonical=None, blocked=()):
        return {"Art A": [Track("a1", "A", "Art", 201)], "Art B": [Track("b1", "B live", "Art", 400)], "Art C": []}[q]
    monkeypatch.setattr(api.yt, "search", fake_search)
    out = json.loads(api.spotify_import("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M", workers=2))
    assert out["ok"] and out["found"] == 2 and out["total"] == 3 and out["name"] == "Mix"
    assert out["limited"] is False
    assert out["missing"] == ["Art C"] and out["unsure"] == ["Art B"]
    ids = [t["id"] for t in json.loads(api.local_playlist(out["index"]))["tracks"]]
    assert ids == ["a1", "b1"]
    prog = json.loads(api.spotify_progress())
    assert prog["state"] == "done" and prog["done"] == 3


def test_import_failures(monkeypatch, tmp_path):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "c"), str(tmp_path / "k"))
    assert not json.loads(api.spotify_import("https://example.com"))["ok"]
    def boom(kind, ident): raise OSError("offline")
    monkeypatch.setattr(sp, "fetch", boom)
    assert not json.loads(api.spotify_import("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"))["ok"]
    assert json.loads(api.spotify_progress())["state"] == "failed"


def test_pick_prefers_the_artist_channel_over_a_closer_reupload():
    want = sp.SpotifyTrack("Smells Like Teen Spirit", "Nirvana", 301)
    official = Track("o", "Nirvana - Smells Like Teen Spirit (Official Music Video)", "Nirvana", 279)
    reupload = Track("r", "Nirvana - Smells Like Teen Spirit", "Lucatone18", 302)
    assert sp.pick(want, [official, reupload]) == (official, True)
    far = Track("f", "Nirvana - Smells Like Teen Spirit (Live)", "Nirvana", 600)
    assert sp.pick(want, [far, reupload]) == (reupload, True)
    topic = Track("t", "Smells Like Teen Spirit", "Nirvana - Topic", 301, topic=True)
    assert sp.pick(want, [reupload, topic]) == (topic, True)
