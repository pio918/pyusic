"""Search history: recent queries, most recent first, and the Up/Down cycling. Pure Python: no Textual import."""
from __future__ import annotations

LIMIT = 20


def push(items: list[str], query: str, limit: int = LIMIT) -> list[str]:
    """Put `query` at the front, dropping an identical older entry, and keep at most `limit` items."""
    q = query.strip()
    if not q:
        return list(items)
    return [q, *(i for i in items if i != q)][:limit]


class History:
    """Cycles through `items` (most recent first). Up goes older, Down goes newer; past the newest
    entry Down gives back the text that was typed before browsing started."""

    def __init__(self, items: list[str]) -> None:
        self.items = list(items)
        self._i: int | None = None     # None: not browsing
        self._typed = ""

    @property
    def browsing(self) -> bool:
        return self._i is not None

    def older(self, current_text: str) -> str:
        if not self.items:
            return current_text
        if self._i is None:
            self._typed = current_text
            self._i = 0
        elif self._i < len(self.items) - 1:
            self._i += 1
        return self.items[self._i]

    def newer(self) -> str:
        if self._i is None:
            return self._typed
        if self._i > 0:
            self._i -= 1
            return self.items[self._i]
        self._i = None
        return self._typed

    def add(self, query: str) -> None:
        self.items = push(self.items, query)
        self._i = None
