from pyusic.core.sleep import FADE, SleepTimer


class Clock:
    t = 1000.0

    def __call__(self):
        return self.t


def make():
    c = Clock()
    return c, SleepTimer(c)


def test_inactive_by_default_and_full_volume():
    _, s = make()
    assert not s.active and s.volume_factor() == 1.0 and not s.expired()


def test_start_remaining_expired():
    c, s = make()
    s.start(30)
    assert s.active and s.remaining() == 1800 and s.minutes_left() == 30
    c.t += 1801
    assert s.expired() and s.remaining() == 0


def test_minutes_left_rounds_up():
    c, s = make()
    s.start(30)
    c.t += 61
    assert s.minutes_left() == 29


def test_fade_only_in_last_seconds():
    c, s = make()
    s.start(1)
    assert s.volume_factor() == 1.0
    c.t += 60 - FADE / 2
    assert abs(s.volume_factor() - 0.5) < 1e-9
    c.t += FADE
    assert s.volume_factor() == 0.0


def test_start_zero_cancels():
    _, s = make()
    s.start(15)
    s.start(0)
    assert not s.active


def test_cycle_through_presets():
    _, s = make()
    assert [s.cycle() for _ in range(5)] == [15, 30, 60, 0, 15]
    assert s.active


def test_cycle_from_custom_time_goes_to_next_larger_preset():
    _, s = make()
    s.start(20)        # set by `ctl sleep 20`
    assert s.cycle() == 30
