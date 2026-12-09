import sqlite3
import threading
from dataclasses import dataclass
from datetime import datetime


@dataclass
class Reminder:
    id: int
    text: str
    due: datetime


class Store:
    def __init__(self, path: str):
        self._lock = threading.RLock()  # el hilo de recordatorios y las peticiones comparten la conexión
        self._db = sqlite3.connect(path, check_same_thread=False)
        self._db.execute(
            "CREATE TABLE IF NOT EXISTS reminders ("
            "id INTEGER PRIMARY KEY, text TEXT NOT NULL, due TEXT NOT NULL, done INTEGER DEFAULT 0)"
        )
        self._db.execute("CREATE TABLE IF NOT EXISTS memories (id INTEGER PRIMARY KEY, text TEXT NOT NULL)")
        self._db.execute("CREATE TABLE IF NOT EXISTS notes (id INTEGER PRIMARY KEY, text TEXT NOT NULL)")
        self._db.commit()

    def add_note(self, text: str) -> None:
        with self._lock:
            if text.strip():
                self._db.execute("INSERT INTO notes (text) VALUES (?)", (text.strip(),))
                self._db.commit()

    def notes(self, limit: int = 10) -> list[str]:
        with self._lock:
            rows = self._db.execute("SELECT text FROM notes ORDER BY id DESC LIMIT ?", (limit,)).fetchall()
            return [t for (t,) in reversed(rows)]

    def add_memory(self, text: str) -> None:
        with self._lock:
            text = text.strip()
            if text and text.lower() not in [m.lower() for m in self.memories()]:
                self._db.execute("INSERT INTO memories (text) VALUES (?)", (text,))
                self._db.commit()

    def memories(self) -> list[str]:
        with self._lock:
            return [t for (t,) in self._db.execute("SELECT text FROM memories ORDER BY id")]

    def forget_memory(self, fragment: str) -> int:
        with self._lock:
            frag = fragment.strip().lower()
            ids = [i for i, t in self._db.execute("SELECT id, text FROM memories") if frag and frag in t.lower()]
            for i in ids:
                self._db.execute("DELETE FROM memories WHERE id = ?", (i,))
            self._db.commit()
            return len(ids)

    def pending_reminders(self) -> list[Reminder]:
        with self._lock:
            rows = self._db.execute("SELECT id, text, due FROM reminders WHERE done = 0 ORDER BY due").fetchall()
            return [Reminder(i, t, datetime.fromisoformat(d)) for i, t, d in rows]

    def add_reminder(self, text: str, due: datetime) -> int:
        with self._lock:
            cur = self._db.execute("INSERT INTO reminders (text, due) VALUES (?, ?)", (text, due.isoformat()))
            self._db.commit()
            return cur.lastrowid

    def due_reminders(self, now: datetime) -> list[Reminder]:
        with self._lock:
            rows = self._db.execute(
                "SELECT id, text, due FROM reminders WHERE done = 0 AND due <= ? ORDER BY due", (now.isoformat(),)
            ).fetchall()
            return [Reminder(i, t, datetime.fromisoformat(d)) for i, t, d in rows]

    def mark_done(self, id: int) -> None:
        with self._lock:
            self._db.execute("UPDATE reminders SET done = 1 WHERE id = ?", (id,))
            self._db.commit()
