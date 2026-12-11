from datetime import datetime
from functools import partial
from typing import Callable

from .store import Reminder, Store


class Scheduler:
    def __init__(self, store: Store, notify: Callable[[Reminder, Callable[[], None]], None]):
        """notify(recordatorio, entregado): llama a entregado() cuando el teléfono de verdad lo tenga."""
        self._store = store
        self._notify = notify
        self._sent: set[int] = set()   # ya encolados en esta corrida; si el hub se reinicia, se vuelven a mandar

    def schedule(self, text: str, due: datetime) -> int:
        return self._store.add_reminder(text, due)

    def tick(self, now: datetime) -> int:
        due = [r for r in self._store.due_reminders(now) if r.id not in self._sent]
        for r in due:
            self._notify(r, partial(self._store.mark_done, r.id))
            self._sent.add(r.id)
        return len(due)

    def pending(self) -> list[Reminder]:
        return self._store.pending_reminders()
