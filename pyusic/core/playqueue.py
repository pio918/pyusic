"""The play queue: which track is next, with shuffle and repeat. No UI, no I/O."""
from __future__ import annotations

import random
from typing import Callable

from pyusic.core.youtube import Track


class PlayQueue:
    def __init__(self) -> None:
        self.tracks: list[Track] = []
        self.order: list[int] = []   # indices into tracks, in play order
        self.pos = -1                # index into order
        self.up_next: list[Track] = []   # played before continuing with `order`, then forgotten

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

    def step(self, step: int, repeat: str, shuffle: bool, auto: bool,
             skip: Callable[[Track], bool] | None = None) -> int | None:
        """Move by `step` and return the new position, or None when playback should stop.

        auto: the track ended by itself (as opposed to the user pressing next/prev).
        skip: tracks for which it is true are passed over (in the direction of `step`).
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
        if skip is None:
            return nxt
        return self._unskipped(nxt, step >= 0, repeat, shuffle, auto, skip)

    def _unskipped(self, nxt: int, forward: bool, repeat: str, shuffle: bool, auto: bool,
                   skip: Callable[[Track], bool]) -> int | None:
        """From the candidate `nxt`, move past skipped tracks. Forward: wrap at the end like step()
        does, but only once, so a queue where everything is skipped ends. Backward: clamp at 0,
        then search forward from there. Never loops forever."""
        wrapped = False
        for _ in range(2 * len(self.order) + 1):
            if not skip(self.tracks[self.order[nxt]]):
                return nxt
            if forward:
                nxt += 1
                if nxt >= len(self.order):
                    if wrapped or not (repeat == "all" or not auto):
                        return None
                    wrapped = True
                    if shuffle:
                        self.build(random.randrange(len(self.tracks)), shuffle)
                    nxt = 0
            else:
                nxt -= 1
                if nxt < 0:
                    nxt, forward, wrapped = 0, True, True   # no wrap for this search
        return None

    def select(self, pos: int) -> Track:
        self.pos = pos
        return self.tracks[self.order[pos]]

    # ---- "up next": a short-lived queue on top of the playlist

    def enqueue(self, track: Track, front: bool = False) -> int:
        """Add to up-next (at the end, or as the very next track). Returns its 1-based place."""
        if front:
            self.up_next.insert(0, track)
            return 1
        self.up_next.append(track)
        return len(self.up_next)

    def pop_next(self, skip: Callable[[Track], bool] | None = None) -> Track | None:
        """The next up-next track that is not skipped (skipped ones are dropped), or None."""
        while self.up_next:
            t = self.up_next.pop(0)
            if skip is None or not skip(t):
                return t
        return None

    def remove(self, i: int) -> None:
        if 0 <= i < len(self.up_next):
            del self.up_next[i]

    def move(self, i: int, delta: int) -> int:
        """Move item i by delta places; returns its new index."""
        j = i + delta
        if not (0 <= i < len(self.up_next) and 0 <= j < len(self.up_next)):
            return i
        self.up_next[i], self.up_next[j] = self.up_next[j], self.up_next[i]
        return j
