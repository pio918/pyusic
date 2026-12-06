import json

import pytest

from pyusic.core import api, spotify as sp
from pyusic.core.youtube import Track


def _page(tracks, title="Mix", extra=None, ident="x"):
    data = {"props": {"pageProps": {"state": {"data": {"entity": {"type": "playlist", "title": title, "id": ident, "trackList": tracks, **(extra or {})}}}}}}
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
    assert sp.pick(sp.SpotifyTrack("Creep", "Radiohead", 0), [live]) == (live, False)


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
    src = api._s().playlists[out["index"]]["source"]
    assert src["id"] == "37i9dQZF1DXcBWIGoYBM5M"
    rv = json.loads(api.playlist_review(out["index"]))["review"]
    assert [(r["state"], r["query"]) for r in rv] == [("missing", "Art C"), ("unsure", "Art B")] and rv[1]["video"]["id"] == "b1"
    assert json.loads(api.playlist_review_done(out["index"], "Art C"))["left"] == 1
    assert [r["query"] for r in json.loads(api.playlist_review(out["index"]))["review"]] == ["Art B"]
    assert json.loads(api.playlist_review(99))["ok"] is False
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


def test_parse_embed_rejects_a_list_with_another_id():
    html = _page([{"title": "A", "subtitle": "x", "duration": 1000}], extra={"id": "OTHERIDOTHERIDOTHERID"})
    with pytest.raises(ValueError):
        sp.parse_embed(html, "playlist", "37i9dQZF1DXcBWIGoYBM5M")
    ok = _page([{"title": "A", "subtitle": "x", "duration": 1000}], extra={"id": "37i9dQZF1DXcBWIGoYBM5M"})
    assert sp.parse_embed(ok, "playlist", "37i9dQZF1DXcBWIGoYBM5M").tracks[0].title == "A"


def test_pick_ignores_unrelated_videos_with_the_right_length():
    want = sp.SpotifyTrack("Slow Dance At The Disco", "Black Pontiac", 122)
    other = Track("n", "DJ Neptune ft. Ruger - BIENVENUE (Official Video)", "DJ Neptune", 122)
    real = Track("r", "Black Pontiac - Slow Dance At The Disco (Official Music Video)", "BLACK PONTIAC", 121)
    assert sp.pick(want, [other, real]) == (real, True)
    assert sp.pick(want, [other]) == (None, False)
    assert sp.pick(sp.SpotifyTrack("Solitude (2009 Remaster)", "Black Sabbath", 0), [Track("s", "Black Sabbath - Solitude", "Black Sabbath", 300)])[0].id == "s"


def test_pick_does_not_swap_the_plain_song_for_its_acoustic_version():
    want = sp.SpotifyTrack("The Unknowing", "Jfarrari", 197)
    acoustic = Track("a", "Jfarrari - The Unknowing (Acoustic) Official Lyric", "Jfarrari", 236)
    plain = Track("p", "Jfarrari - The Unknowing", "Someone Else", 198)
    assert sp.pick(want, [acoustic, plain]) == (plain, True)
    assert sp.pick(want, [acoustic]) == (acoustic, False)          # only the other version exists: offered, flagged
    want_ac = sp.SpotifyTrack("The Unknowing - Acoustic", "Jfarrari", 235)
    assert sp.pick(want_ac, [plain, acoustic])[0] == acoustic


def test_queries_and_repeated(monkeypatch, tmp_path):
    assert sp.SpotifyTrack("Real", "Stony Kill, Other", 283).queries()[:2] == ["Stony Kill Real", '"Real" Stony Kill']
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "c"), str(tmp_path / "k"))
    data = sp.SpotifyList("playlist", "x", "Mix", [sp.SpotifyTrack("Real", "Stony Kill", 283), sp.SpotifyTrack("Real", "Stony Kill", 283)])
    monkeypatch.setattr(sp, "fetch", lambda kind, ident: data)
    asked = []

    async def fake_search(q, n=30, canonical=None, blocked=()):
        asked.append(q)
        return [Track("r", "Real", "Stony Kill", 284)] if q.startswith('"') else [Track("z", "Stupid (Live)", "Stony Kill", 257)]
    monkeypatch.setattr(api.yt, "search", fake_search)
    out = json.loads(api.spotify_import("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M", workers=1))
    assert out["found"] == 2 and out["repeated"] == 1 and any(q.startswith('"Real"') for q in asked)


def test_parse_url_takes_the_last_link_when_two_are_pasted_together():
    old = "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"
    new = "https://open.spotify.com/playlist/5hWhQfUs7N3Tjy36KDEhdF?si=abc"
    assert sp.parse_url(old + new) == ("playlist", "5hWhQfUs7N3Tjy36KDEhdF")
    assert sp.parse_url(old + " " + "spotify:album:2guirTSEqLizK7j9i1MTTZ") == ("album", "2guirTSEqLizK7j9i1MTTZ")


def test_pick_prefers_the_artists_long_official_video_over_a_third_party_upload():
    want = sp.SpotifyTrack("Under My Skin", "Maudlin Strangers", 270)
    official = Track("o", "Maudlin Strangers - Under My Skin (Official Video)", "Maudlin Strangers", 427)
    other = Track("x", "Maudlin Strangers - Under My Skin", "rtlamotte", 262)
    assert sp.pick(want, [official, other]) == (official, False)          # official, flagged: much longer than the song
    assert sp.pick(want, [other]) == (other, True)
    huge = Track("h", "Maudlin Strangers - Under My Skin (Official Video)", "Maudlin Strangers", 900)
    assert sp.pick(want, [huge, other]) == (other, True)
