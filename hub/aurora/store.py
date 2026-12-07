import sqlite3
from dataclasses import dataclass
from datetime import datetime


@dataclass
class Reminder:
    id: int
    text: str
    due: datetime


class Store:
    def __init__(self, path: str):
        self._db = sqlite3.connect(path, check_same_thread=False)
        self._db.execute(
            "CREATE TABLE IF NOT EXISTS reminders ("
            "id INTEGER PRIMARY KEY, text TEXT NOT NULL, due TEXT NOT NULL, done INTEGER DEFAULT 0)"
        )
        self._db.commit()

    def add_reminder(self, text: str, due: datetime) -> int:
        cur = self._db.execute("INSERT INTO reminders (text, due) VALUES (?, ?)", (text, due.isoformat()))
        self._db.commit()
        return cur.lastrowid

    def due_reminders(self, now: datetime) -> list[Reminder]:
        rows = self._db.execute(
            "SELECT id, text, due FROM reminders WHERE done = 0 AND due <= ? ORDER BY due", (now.isoformat(),)
        ).fetchall()
        return [Reminder(i, t, datetime.fromisoformat(d)) for i, t, d in rows]

    def mark_done(self, id: int) -> None:
        self._db.execute("UPDATE reminders SET done = 1 WHERE id = ?", (id,))
        self._db.commit()
