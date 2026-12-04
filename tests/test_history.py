from pyusic.core.history import LIMIT, History, push


def test_push_puts_newest_first():
    assert push([], "a") == ["a"]
    assert push(["b", "a"], "c") == ["c", "b", "a"]


def test_push_moves_existing_query_to_front():
    assert push(["c", "b", "a"], "b") == ["b", "c", "a"]


def test_push_ignores_blank_and_strips():
    assert push(["a"], "   ") == ["a"]
    assert push(["a"], " b ") == ["b", "a"]


def test_push_limit():
    items = [str(i) for i in range(LIMIT)]
    out = push(items, "new")
    assert len(out) == LIMIT
    assert out[0] == "new" and "19" not in out
    assert push(items, "3")[0] == "3" and len(push(items, "3")) == LIMIT


def test_older_and_newer_boundaries():
    h = History(["b", "a"])
    assert not h.browsing
    assert h.older("") == "b"
    assert h.older("") == "a"
    assert h.older("") == "a"          # oldest: stays there
    assert h.newer() == "b"
    assert h.newer() == ""             # past the newest: back to the typed text


def test_typed_text_is_restored():
    h = History(["b", "a"])
    assert h.older("xy") == "b"
    assert h.older("b") == "a"
    assert h.newer() == "b"
    assert h.newer() == "xy"
    assert not h.browsing


def test_empty_history_keeps_text():
    h = History([])
    assert h.older("typed") == "typed"


def test_add_resets_browsing():
    h = History(["a"])
    h.older("")
    h.add("z")
    assert h.items == ["z", "a"] and not h.browsing
