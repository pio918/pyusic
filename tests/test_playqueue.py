from pyusic.core.playqueue import PlayQueue
from pyusic.core.youtube import Track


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


def test_up_next_order_and_front():
    q = make(3)
    a, b, c = tracks(3)
    assert q.enqueue(a) == 1 and q.enqueue(b) == 2
    assert q.enqueue(c, front=True) == 1
    assert [t.id for t in q.up_next] == ["id2", "id0", "id1"]
    assert q.pop_next().id == "id2" and len(q.up_next) == 2


def test_up_next_does_not_move_the_main_position():
    q = make(3, start=1)
    q.enqueue(tracks(1)[0])
    q.pop_next()
    assert q.pos == 1 and q.step(1, "off", False, auto=True) == 2


def test_up_next_remove_and_move():
    q = make(1)
    for t in tracks(3):
        q.enqueue(t)
    assert q.move(0, 1) == 1 and [t.id for t in q.up_next] == ["id1", "id0", "id2"]
    assert q.move(0, -1) == 0          # out of range: unchanged
    q.remove(1)
    assert [t.id for t in q.up_next] == ["id1", "id2"]
    q.remove(9)                        # out of range: ignored
    assert len(q.up_next) == 2
    assert PlayQueue().pop_next() is None


# ---- skip: passing over dead tracks

def dead(*ids):
    return lambda t: t.id in ids


def test_skip_in_the_middle_forward_and_backward():
    q = make(5, start=0)
    assert q.step(1, "off", False, auto=False, skip=dead("id1")) == 2
    assert q.step(1, "off", False, auto=True, skip=dead("id1", "id2")) == 3
    q = make(5, start=3)
    assert q.step(-1, "off", False, auto=False, skip=dead("id2")) == 1


def test_skip_none_is_the_same_as_no_skip():
    q = make(4, start=1)
    assert q.step(1, "off", False, auto=True, skip=None) == q.step(1, "off", False, auto=True) == 2


def test_skip_zero_step_counts_as_forward():
    q = make(3, start=0)
    assert q.step(0, "off", False, auto=False, skip=dead("id0")) == 1


def test_skip_at_end_with_repeat_off_stops_when_auto():
    q = make(4, start=2)
    assert q.step(1, "off", False, auto=True, skip=dead("id3")) is None


def test_skip_at_end_with_repeat_off_manual_next_wraps_to_first_alive():
    q = make(4, start=2)
    assert q.step(1, "off", False, auto=False, skip=dead("id3", "id0")) == 1


def test_skip_at_end_with_repeat_all_wraps_and_skips_from_zero():
    q = make(4, start=2)
    assert q.step(1, "all", False, auto=True, skip=dead("id3", "id0")) == 1


def test_skip_wrap_with_shuffle_keeps_order_a_permutation():
    for _ in range(20):
        q = make(5, start=4, shuffle=True)
        pos = q.step(1, "all", True, auto=True, skip=dead("id0"))
        assert pos is not None and q.current.id != "id0"
        assert sorted(q.order) == list(range(5))


def test_everything_skipped_stops_and_never_loops():
    q = make(3, start=1)
    everything = lambda t: True
    assert q.step(1, "all", False, auto=True, skip=everything) is None
    assert q.step(1, "off", False, auto=False, skip=everything) is None
    assert q.step(-1, "all", False, auto=True, skip=everything) is None
    q = make(3, start=1, shuffle=True)
    assert q.step(1, "all", True, auto=True, skip=everything) is None


def test_backward_clamps_to_zero_then_goes_forward_when_zero_is_skipped():
    q = make(3, start=1)
    assert q.step(-1, "off", False, auto=False, skip=dead("id0")) == 1
    assert q.step(-1, "off", False, auto=False, skip=dead("id0", "id1")) == 2


def test_backward_with_nothing_alive_after_start_is_none():
    q = make(3, start=2)
    assert q.step(-1, "off", False, auto=False, skip=dead("id0", "id1", "id2")) is None
    assert q.step(-1, "off", False, auto=False, skip=dead("id1", "id0")) == 2


def test_backward_clamp_without_skips_is_unchanged():
    q = make(3, start=1)
    assert q.step(-1, "off", False, auto=False, skip=dead()) == 0


def test_pop_next_skips_and_drops_dead_up_next():
    q = make(2)
    a, b, c = tracks(3)
    for t in (a, b, c):
        q.enqueue(t)
    assert q.pop_next(skip=dead("id0", "id1")).id == "id2"
    assert q.up_next == []               # the skipped ones were discarded


def test_pop_next_all_skipped_returns_none_and_empties():
    q = make(2)
    for t in tracks(2):
        q.enqueue(t)
    assert q.pop_next(skip=lambda t: True) is None
    assert q.up_next == []


def test_pop_next_keeps_remaining_up_next():
    q = make(2)
    for t in tracks(3):
        q.enqueue(t)
    assert q.pop_next(skip=dead("id0")).id == "id1"
    assert [t.id for t in q.up_next] == ["id2"]
    assert q.pop_next().id == "id2"
