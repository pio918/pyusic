from pyusic.playqueue import PlayQueue
from pyusic.youtube import Track


def tracks(n):
    return [Track(f"id{i}", f"t{i}") for i in range(n)]


def make(n=4, start=0, shuffle=False):
    q = PlayQueue()
    q.load(tracks(n), start, shuffle)
    return q


def test_sequential_order_and_start():
    q = make(4, start=2)
    assert q.order == [0, 1, 2, 3] and q.pos == 2 and q.current.id == "id2"


def test_shuffle_starts_with_chosen_track_and_keeps_all():
    for _ in range(20):
        q = make(6, start=3, shuffle=True)
        assert q.order[0] == 3 and q.pos == 0
        assert sorted(q.order) == list(range(6))


def test_next_prev():
    q = make(3)
    assert q.step(1, "off", False, auto=False) == 1
    q.select(1)
    assert q.step(-1, "off", False, auto=False) == 0


def test_prev_at_start_clamps_to_zero():
    assert make(3).step(-1, "off", False, auto=False) == 0


def test_end_of_queue_auto_stops_when_repeat_off():
    q = make(3, start=2)
    assert q.step(1, "off", False, auto=True) is None


def test_end_of_queue_auto_wraps_with_repeat_all():
    q = make(3, start=2)
    assert q.step(1, "all", False, auto=True) == 0


def test_end_of_queue_manual_next_wraps_even_without_repeat():
    q = make(3, start=2)
    assert q.step(1, "off", False, auto=False) == 0


def test_repeat_one_only_on_auto():
    q = make(3, start=1)
    assert q.step(1, "one", False, auto=True) == 1
    assert q.step(1, "one", False, auto=False) == 2


def test_wrap_with_shuffle_rebuilds_order():
    q = make(5, start=0, shuffle=True)
    q.select(4)
    assert q.step(1, "all", True, auto=True) == 0
    assert sorted(q.order) == list(range(5))


def test_reshuffle_keeps_current_track():
    q = make(6, start=4)
    q.reshuffle(True)
    assert q.current.id == "id4" and q.pos == 0
    q.reshuffle(False)
    assert q.current.id == "id4" and q.order == list(range(6))


def test_empty_queue():
    q = PlayQueue()
    assert not q and q.current is None
    assert q.step(1, "all", False, auto=True) is None
    q.reshuffle(True)  # must not raise
