import time
from collections import defaultdict, deque


class AuthThrottle:
    """Frena las contraseñas equivocadas repetidas desde un mismo origen (el hub escucha en la red)."""

    def __init__(self, limit: int = 10, window: float = 60.0, clock=time.monotonic):
        self._limit, self._window, self._clock = limit, window, clock
        self._fails: dict[str, deque] = defaultdict(deque)

    def blocked(self, who: str) -> bool:
        q, now = self._fails[who], self._clock()
        while q and now - q[0] > self._window:
            q.popleft()
        return len(q) >= self._limit

    def failed(self, who: str) -> None:
        self._fails[who].append(self._clock())
