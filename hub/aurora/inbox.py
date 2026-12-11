import threading
from dataclasses import dataclass, replace
from datetime import datetime
from typing import Callable

from .config import Config

KEEP = 200   # tope de notificaciones guardadas (pendientes + vistas de hoy)


@dataclass
class Notification:
    app: str
    chat: str | None
    text: str | None
    key: str
    ts: datetime
    seen: bool = False   # ya no está en la barra del teléfono: la abriste o la quitaste


class Inbox:
    """Lo mismo que ves en tu barra de notificaciones, más las que ya viste hoy (marcadas como vistas).

    El teléfono avisa cada notificación nueva, cuál se quitó, y de vez en cuando manda la lista completa de lo
    que sigue en la barra (sync): así nada se pierde aunque el hub estuviera apagado o sin red. Con [store], lo
    guardado sobrevive a un reinicio del hub.
    """

    def __init__(self, config: Config, store=None, now: Callable[[], datetime] = datetime.now):
        self._config, self._store, self._now = config, store, now
        self._items: dict[str, Notification] = {}
        self._lock = threading.RLock()   # el teléfono manda notificaciones en paralelo mientras Aurora las lee
        if store is not None:
            for n in store.load_notifications():
                self._items[n.key] = n
            self._prune()

    def _allowed(self, n: Notification) -> bool:
        if n.app in self._config.excluded_apps:
            return False
        return not (n.chat is not None and n.chat in self._config.excluded_chats)

    def _put(self, n: Notification) -> None:
        self._items.pop(n.key, None)   # WhatsApp reutiliza la clave al actualizar: la versión nueva reemplaza
        self._items[n.key] = n
        if self._store is not None:
            self._store.save_notification(n)

    def ingest(self, n: Notification) -> bool:
        if not self._allowed(n):
            return False
        with self._lock:
            self._put(replace(n, seen=False))
            self._prune()
        return True

    def sync(self, active: list[Notification]) -> int:
        """[active] es todo lo que sigue en la barra ahora. Lo que el hub creía pendiente y ya no está, se vio."""
        keys = set()
        with self._lock:
            for n in active:
                if self._allowed(n):
                    keys.add(n.key)
                    old = self._items.get(n.key)
                    if old is None or old.seen or old.text != n.text or old.chat != n.chat:
                        self._put(replace(n, seen=False))
            for n in [x for x in self._items.values() if not x.seen and x.key not in keys]:
                self._put(replace(n, seen=True))
            self._prune()
        return len(keys)

    def mark_seen(self, key: str) -> bool:
        with self._lock:
            n = self._items.get(key)
            if n is None or n.seen:
                return False
            self._put(replace(n, seen=True))
            return True

    def _prune(self) -> None:
        today = self._now().date()
        # lo visto de otros días ya no interesa; lo pendiente se queda aunque sea de ayer (sigue en tu barra)
        drop = [k for k, n in self._items.items() if n.seen and n.ts.date() < today]
        ordered = sorted(self._items.values(), key=lambda n: n.ts)
        drop += [n.key for n in ordered[:max(0, len(ordered) - KEEP)]]
        for k in set(drop):
            self._items.pop(k, None)
        if drop and self._store is not None:
            self._store.delete_notifications(list(set(drop)))

    def unread(self) -> list[Notification]:
        with self._lock:
            return sorted((n for n in self._items.values() if not n.seen), key=lambda n: n.ts)

    def seen_today(self) -> list[Notification]:
        today = self._now().date()
        with self._lock:
            return sorted((n for n in self._items.values() if n.seen and n.ts.date() == today), key=lambda n: n.ts)
