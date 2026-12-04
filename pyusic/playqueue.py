"""The play queue: which track is next, with shuffle and repeat. No UI, no I/O."""
from __future__ import annotations

import random

from .youtube import Track


class PlayQueue:
    def __init__(self) -> None:
        self.tracks: list[Track] = []
        self.order: list[int] = []   # indices into tracks, in play order
        self.pos = -1                # index into order

    def __bool__(self) -> bool:
        return bool(self.tracks)

    @property
    def current(self) -> Track | None:
        if 0 <= self.pos < len(self.order):
            return self.tracks[self.order[self.pos]]
        return None

    def load(self, tracks: list[Track], start: int, shuffle: bool) -> None:
        self.tracks = list(tracks)
        self.build(start, shuffle)

    def build(self, first: int, shuffle: bool) -> None:
        """(Re)build the play order so that tracks[first] is the one playing."""
        self.order = list(range(len(self.tracks)))
        if shuffle:
            rest = [i for i in self.order if i != first]
            random.shuffle(rest)
            self.order = [first] + rest
            self.pos = 0
        else:
            self.pos = first

    def reshuffle(self, shuffle: bool) -> None:
        """Shuffle was toggled: keep the current track, rebuild the order around it."""
        if self.tracks and self.current is not None:
            self.build(self.order[self.pos], shuffle)

    def step(self, step: int, repeat: str, shuffle: bool, auto: bool) -> int | None:
        """Move by `step` and return the new position, or None when playback should stop.

        auto: the track ended by itself (as opposed to the user pressing next/prev).
        """
        if not self.tracks:
            return None
        if auto and repeat == "one":
            return self.pos
        nxt = self.pos + step
        if nxt >= len(self.order):
            if repeat == "all" or not auto:
                if shuffle:
                    self.build(random.randrange(len(self.tracks)), shuffle)
                nxt = 0
            else:
                return None
        elif nxt < 0:
            nxt = 0
        return nxt

    def select(self, pos: int) -> Track:
        self.pos = pos
        return self.tracks[self.order[pos]]
