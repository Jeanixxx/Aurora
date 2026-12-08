import threading
import uuid
from collections import deque


class Outbox:
    """Cola de órdenes para el teléfono, con acuse de recibo: el hub no afirma que algo se hizo
    hasta que el teléfono lo reporta."""

    def __init__(self):
        self._q: deque = deque()
        self._events: dict[str, threading.Event] = {}
        self._results: dict[str, tuple[bool, str]] = {}
        self._lock = threading.Lock()
        self.last_id: str | None = None

    def push(self, cmd: dict) -> str:
        cid = uuid.uuid4().hex
        with self._lock:
            self._events[cid] = threading.Event()
            self._q.append({**cmd, "id": cid})
            self.last_id = cid
        return cid

    def pop_all(self) -> list[dict]:
        with self._lock:
            out = list(self._q)
            self._q.clear()
        return out

    def report(self, cid: str, ok: bool, detail: str) -> bool:
        with self._lock:
            ev = self._events.get(cid)
            if ev is None:
                return False
            self._results[cid] = (ok, detail)
        ev.set()
        return True

    def wait(self, cid: str, timeout: float) -> tuple[bool, str] | None:
        ev = self._events.get(cid)
        if ev is None or not ev.wait(timeout):
            return None
        return self._results.get(cid)
