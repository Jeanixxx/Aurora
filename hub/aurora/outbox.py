import threading
import time
import uuid
from collections import deque


class Outbox:
    """Cola de órdenes para el teléfono, con acuse de recibo: el hub no afirma que algo se hizo
    hasta que el teléfono lo reporta."""

    KEEP = 3600.0  # tras una hora ya nadie espera el acuse de una orden: se olvida para no crecer sin fin

    def __init__(self, clock=time.monotonic, reply_ttl: float = 30.0):
        self._clock = clock
        self._reply_ttl = reply_ttl
        self._q: deque = deque()
        self._events: dict[str, threading.Event] = {}
        self._results: dict[str, tuple[bool, str]] = {}
        self._born: dict[str, float] = {}
        self._lock = threading.Lock()
        self.last_id: str | None = None
        self.last_reply_id: str | None = None

    def push(self, cmd: dict) -> str:
        cid = uuid.uuid4().hex
        with self._lock:
            now = self._clock()
            for old in [c for c, t in self._born.items() if now - t > self.KEEP]:
                self._born.pop(old); self._events.pop(old, None); self._results.pop(old, None)
            self._born[cid] = now
            self._events[cid] = threading.Event()
            self._q.append(({**cmd, "id": cid}, self._clock()))
            self.last_id = cid
            if cmd.get("type") == "reply":
                self.last_reply_id = cid
        return cid

    def pop_all(self) -> list[dict]:
        with self._lock:
            now = self._clock()
            # una respuesta que el usuario ya dio por no confirmada nunca debe salir tarde
            out = [c for c, t in self._q if c["type"] not in ("reply", "event") or now - t <= self._reply_ttl]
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
