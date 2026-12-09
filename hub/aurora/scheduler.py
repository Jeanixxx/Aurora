from datetime import datetime
from typing import Callable

from .store import Reminder, Store


class Scheduler:
    def __init__(self, store: Store, notify: Callable[[Reminder], None]):
        self._store = store
        self._notify = notify

    def schedule(self, text: str, due: datetime) -> int:
        return self._store.add_reminder(text, due)

    def tick(self, now: datetime) -> int:
        due = self._store.due_reminders(now)
        for r in due:
            self._notify(r)
            self._store.mark_done(r.id)
        return len(due)

    def pending(self) -> list[Reminder]:
        return self._store.pending_reminders()
