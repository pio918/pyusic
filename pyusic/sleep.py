"""Sleep timer: a deadline plus a volume fade over its last seconds. No UI, no I/O."""
from __future__ import annotations

import time

PRESETS = [0, 15, 30, 60]    # minutes; 0 = off
FADE = 10.0                  # seconds


class SleepTimer:
    def __init__(self, clock=time.monotonic) -> None:  # noqa: ANN001
        self.clock = clock
        self.deadline: float | None = None

    @property
    def active(self) -> bool:
        return self.deadline is not None

    def start(self, minutes: float) -> None:
        self.deadline = self.clock() + minutes * 60 if minutes > 0 else None

    def cancel(self) -> None:
        self.deadline = None

    def cycle(self) -> int:
        """Next preset after the current one (by remaining time); returns minutes (0 = off)."""
        left = self.minutes_left()
        nxt = next((m for m in PRESETS if m > left), 0) if self.active else PRESETS[1]
        self.start(nxt)
        return nxt

    def remaining(self) -> float:
        return max(0.0, self.deadline - self.clock()) if self.deadline is not None else 0.0

    def minutes_left(self) -> int:
        return int(self.remaining() // 60) + (1 if self.remaining() % 60 else 0)

    def expired(self) -> bool:
        return self.deadline is not None and self.clock() >= self.deadline

    def volume_factor(self) -> float:
        """1.0 until the last FADE seconds, then linearly down to 0."""
        if self.deadline is None:
            return 1.0
        return max(0.0, min(1.0, self.remaining() / FADE))
