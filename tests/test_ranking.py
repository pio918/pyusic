"""Search ranking (core/ranking.py, core/canon.py): real YouTube results for 'crawling linkin park', recorded."""
import json

import pyusic.core.api as api
from pyusic.core import canon
from pyusic.core.ranking import chan_name, infer_artist, rank
from pyusic.core.youtube import Track

# (title, channel, topic, duration, verified, views)
CRAWLING = [
    ("Linkin Park - Crawling (Lyrics)", "Rizvscreation", False, 217, False, 1_735_510),
    ("Linkin Park - Crawling (Audio)", "YOUMUSIC", False, 217, True, 2_377_922),
    ("Crawling [Official HD Music Video] - Linkin Park", "Linkin Park", False, 217, True, 500_754_987),
    ("Crawling [Official One More Light Live] - Linkin Park", "Linkin Park", False, 187, True, 63_084_132),
    ("Linkin Park - Crawling (Live In Texas)", "Linkin Park", False, 221, True, 4_286_758),
    ("Crawling", "Linkin Park", True, 210, True, 1_781_909),
    ("Linkin Park - Crawling / Lyrics", "riot wav", False, 210, False, 735_735),
    ("Linkin Park", "Linkin Park", False, 95, True, 900_000),                 # the artist, not a song
    ("Linkin Park - Crawling (Ultimate Mashup)", "oyqea LLC.", False, 363, False, 229_064),
    ("Linkin Park Greatest Hits Full Album", "Some Mixer", False, 4261, False, 5_000_000),
    ("Linkin Park - Crawling (live stream)", "Streamer", False, 0, False, 0),
]


def entries(rows=CRAWLING):
    return [(Track(f"id{i}", t, ch, d, top), v, views) for i, (t, ch, top, d, v, views) in enumerate(rows)]


def titles(tracks):
    return [t.title for t in tracks]


def test_artist_channel_first_and_reposts_below():
    out = rank(entries(), "crawling linkin park")
    assert out[0].topic and out[0].title == "Crawling"                       # the official Topic audio
    assert {t.channel for t in out[:4]} == {"Linkin Park"}                  # artist's own uploads fill the top
    assert out.index(next(t for t in out if t.channel == "Rizvscreation")) >= 5
    assert out[-1].duration == 0 or out[-1].title.startswith("Linkin Park Greatest") or out[-1].title == "Linkin Park"


def test_artist_page_and_compilations_go_to_the_bottom():
    out = titles(rank(entries(), "crawling linkin park"))
    assert out.index("Linkin Park") > out.index("Linkin Park - Crawling (Lyrics)")           # the artist is not a song
    assert out.index("Linkin Park Greatest Hits Full Album") > out.index("Linkin Park - Crawling (Lyrics)")
    assert len(out) == len(CRAWLING)                                                        # nothing is dropped


def test_infer_artist_from_verified_or_topic_channels_in_the_query():
    assert infer_artist(entries(), "crawling linkin park") == "Linkin Park"
    assert infer_artist(entries(), "crawling") == ""                                        # the query does not name an artist
    assert chan_name("LinkinParkVEVO") == "LinkinPark" and chan_name("Queen Official") == "Queen"


def test_canonical_artist_helps_when_the_query_has_no_artist():
    out = rank(entries(), "crawling", canonical=("Linkin Park", "Crawling"))
    assert out[0].channel == "Linkin Park" and out[0].topic
    plain = rank(entries(), "crawling")                                                     # without it: still sane, fewer boosts
    assert plain[0].title in {"Crawling", "Crawling [Official HD Music Video] - Linkin Park"}


def test_penalties_apply_only_when_not_asked_for():
    rows = [("Song (Live)", "Band", False, 200, True, 10), ("Song", "Band", False, 200, True, 10)]
    assert titles(rank(entries(rows), "band song")) == ["Song", "Song (Live)"]
    assert titles(rank(entries(rows[:1] + rows[1:]), "band song live"))[0] == "Song (Live)"


def test_blocked_channels_are_hidden():
    out = rank(entries(), "crawling linkin park", blocked=["riot wav", "YOUMUSIC"])
    assert all(t.channel not in ("riot wav", "YOUMUSIC") for t in out) and len(out) == len(CRAWLING) - 2


def test_canon_lookup_accepts_only_a_good_match(monkeypatch):
    canon._cache.clear()
    res = {"results": [{"artistName": "Linkin Park", "trackName": "Crawling"}]}
    assert canon.lookup("crawling linkin park", fetch=lambda u: res) == ("Linkin Park", "Crawling")
    other = {"results": [{"artistName": "Somebody", "trackName": "Unrelated Song"}]}
    assert canon.lookup("crawling linkin park x", fetch=lambda u: other) is None
    assert canon.lookup("ab", fetch=lambda u: res) is None                                   # too short to be worth a request


def test_facade_search_uses_ranking_and_blocklist(tmp_path, monkeypatch):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "files" / "config"), str(tmp_path / "cache"))
    raw = {"entries": [{"id": f"id{i}", "title": t, "channel": ch + (" - Topic" if top else ""), "duration": d,
                        "channel_is_verified": v, "view_count": views} for i, (t, ch, top, d, v, views) in enumerate(CRAWLING)]}
    monkeypatch.setattr(api.yt, "_extractor", lambda url, flat, end: raw)
    r = json.loads(api.search("crawling linkin park"))
    assert r["ok"] and r["tracks"][0]["title"] == "Crawling" and r["tracks"][0]["topic"] is True
    api._s().settings["blocked_channels"] = ["Rizvscreation"]
    r = json.loads(api.search("crawling linkin park"))
    assert all(t["channel"] != "Rizvscreation" for t in r["tracks"])


def test_blocking_a_channel_through_the_facade(tmp_path, monkeypatch):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "files" / "config"), str(tmp_path / "cache"))
    assert json.loads(api.channel_block("  Bad   Channel "))["channels"] == ["Bad Channel"]
    assert json.loads(api.channel_block("bad channel"))["channels"] == ["Bad Channel"]          # no duplicates
    assert json.loads(api.channel_block(""))["ok"] is False
    assert json.loads(api.channels_blocked())["channels"] == ["Bad Channel"]
    assert json.loads(api.channel_unblock("BAD CHANNEL"))["channels"] == []


def test_discover_skips_blocked_channels_and_reposts():
    from pyusic.core.discover import _keep
    from pyusic.core.ranking import is_blocked, looks_like_repost
    class S:
        settings = {"blocked_channels": ["Spam Mix"]}
        def is_dead(self, i): return False
    ok = Track("a", "Song (Official Video)", "Band", 200)
    assert _keep(S(), ok, set())
    assert not _keep(S(), Track("b", "Whatever", "Spam Mix - Topic", 200), set())               # blocked, suffix ignored
    assert looks_like_repost(Track("c", "Linkin Park - Crawling (Lyrics)", "Rizvscreation", 200))
    assert not looks_like_repost(Track("d", "Crawling", "Linkin Park", 200, topic=True))
    assert not looks_like_repost(Track("e", "Linkin Park - Crawling", "Linkin Park", 200))
    assert is_blocked(Track("f", "x", "SPAM mix", 1), ["spam mix"])


# ---- albums and playlists in search ----

PLS = [
    {"id": "PL1", "title": "Use Your Illusion 2 Full Album", "channel": "Big Titty", "url": "u1"},
    {"id": "OLAK5uy_abc", "title": "Use Your Illusion I", "channel": "Guns N' Roses - Topic", "url": "u2"},
    {"id": "PL3", "title": "Guns N' Roses 'Use Your Illusion (Super Deluxe)' Album", "channel": "GunsNRosesVEVO", "url": "u3"},
    {"id": "PL4", "title": "Best of Guns N' Roses - Use Your Illusion", "channel": "Evan Cleary", "url": "u4"},
    {"id": "PL5", "title": "Cooking pasta in 10 minutes", "channel": "Chef", "url": "u5"},
    {"id": "PL6", "title": "Use Your Illusion Music Videos", "channel": "David Wilbur", "url": "u6"},
]


def test_playlists_official_album_first_and_noise_dropped():
    from pyusic.core.ranking import rank_playlists
    out = rank_playlists(PLS, "guns and roses use your illusion")
    assert out[0]["id"] in {"OLAK5uy_abc", "PL3"} and out[0]["official"] is True
    assert "PL5" not in [p["id"] for p in out]                                                  # unrelated: left out
    assert [p["id"] for p in out].index("PL4") > [p["id"] for p in out].index("PL3")           # 'best of' goes down
    assert rank_playlists(PLS, "") == [] and len(rank_playlists(PLS, "guns and roses use your illusion", 2)) == 2


def test_facade_search_playlists(tmp_path, monkeypatch):
    monkeypatch.setattr(api.ytdlp_api, "version", lambda: "b")
    api.init(str(tmp_path / "files" / "config"), str(tmp_path / "cache"))
    raw = {"entries": [{"id": p["id"], "title": p["title"], "channel": p["channel"]} for p in PLS] + [{"id": "xyz", "title": "a video"}]}
    monkeypatch.setattr(api.yt, "_extractor", lambda url, flat, end: raw)
    r = json.loads(api.search_playlists("guns and roses use your illusion"))
    assert r["ok"] and r["playlists"][0]["url"].startswith("https://www.youtube.com/playlist?list=")
    api._s().settings["blocked_channels"] = ["GunsNRosesVEVO", "Guns N' Roses"]
    ids = [p["id"] for p in json.loads(api.search_playlists("guns and roses use your illusion"))["playlists"]]
    assert "PL3" not in ids and "OLAK5uy_abc" not in ids
    def boom(url, flat, end): raise RuntimeError("network down")
    monkeypatch.setattr(api.yt, "_extractor", boom)
    assert json.loads(api.search_playlists("anything"))["playlists"] == []


def test_channel_names_with_a_label_word_and_accents():
    assert chan_name("EminemMusic") == "Eminem" and chan_name("Adele Official") == "Adele" and chan_name("Queen Records") == "Queen"
    assert chan_name("Music") == "Music" and chan_name("TV") == "TV"                       # nothing left of the name: keep it
    rows = [("Bocca Di Rosa", "Fabrizio De André", False, 186, True, 9), ("Bocca di rosa (cover)", "cisaraunome", False, 190, False, 9_000_000)]
    assert rank(entries(rows), "Fabrizio De Andrè Bocca di rosa")[0].channel == "Fabrizio De André"      # accents do not matter


def test_non_songs_dupes_and_live_go_down_without_an_artist_in_the_query():
    rows = [
        ("Master of Puppets (Remastered)", "Metallica", False, 516, True, 900), ("Master of Puppets (Remastered)", "Metallica", False, 516, True, 900),
        ("Master of Puppets Cassette Review", "KEVIN", False, 334, False, 50), ("Master of Puppets", "SNL", False, 16, False, 70),
        ("Metallica: Master of Puppets (Live in Cardiff)", "Metallica", False, 564, True, 500),
        ("Master of Puppets (Lyrics)", "7clouds", False, 500, True, 800), ("Master of Puppets (Official Video)", "Metallica", False, 500, True, 800),
    ]
    out = titles(rank(entries(rows), "master of puppets"))
    assert out.count("Master of Puppets (Remastered)") == 1                                 # same upload twice: once
    assert out[0].startswith("Master of Puppets") and "Metallica" in [t.channel for t in rank(entries(rows), "master of puppets")][:2]
    assert out.index("Master of Puppets Cassette Review") > out.index("Master of Puppets (Lyrics)")
    assert out[-2:] != ["Master of Puppets (Official Video)", "Metallica: Master of Puppets (Live in Cardiff)"]


def test_a_channel_named_like_the_song_is_not_the_artist():
    rows = [("Back in Black", "Back in Black - Topic", True, 239, True, 10), ("AC/DC - Back In Black (Official 4K Video)", "AC/DC", False, 254, True, 900),
            ("Back In Black (Live)", "AC/DC", False, 258, True, 100)]
    assert rank(entries(rows), "back in black")[0].channel == "AC/DC"


def test_official_albums_from_the_releases_tab():
    from pyusic.core.ranking import official_albums
    rel = [{"id": "OLAK5uy_1", "title": "Master of Puppets", "url": "u1"}, {"id": "OLAK5uy_2", "title": "Master of Puppets (Remastered Deluxe Box Set)", "url": "u2"},
           {"id": "OLAK5uy_3", "title": "72 Seasons", "url": "u3"}]
    out = official_albums(rel, "Metallica Master of Puppets", "Metallica", 3)
    assert [o["id"] for o in out][0] == "OLAK5uy_1" and all(o["official"] for o in out) and "OLAK5uy_3" not in [o["id"] for o in out]
    assert len(official_albums(rel, "metallica", "Metallica", 2)) == 2                        # only the artist: their albums
