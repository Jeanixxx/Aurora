import sqlite3
import threading
import unicodedata
from dataclasses import dataclass
from datetime import datetime

from .inbox import Notification


def _fold(s: str) -> str:
    """Minúsculas y sin acentos: «olvida lo de mamá» debe encontrar «mama»."""
    return "".join(c for c in unicodedata.normalize("NFD", s.strip().lower()) if unicodedata.category(c) != "Mn")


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
        if "created_at" not in [r[1] for r in self._db.execute("PRAGMA table_info(memories)")]:
            self._db.execute("ALTER TABLE memories ADD COLUMN created_at TEXT")   # migración aditiva: la base anterior sigue válida
        self._db.execute(
            "CREATE TABLE IF NOT EXISTS habits (id INTEGER PRIMARY KEY, kind TEXT NOT NULL, key TEXT NOT NULL, value TEXT NOT NULL, "
            "count INTEGER NOT NULL DEFAULT 0, last_at TEXT NOT NULL, UNIQUE(kind, key, value))"
        )
        self._db.execute("CREATE TABLE IF NOT EXISTS notes (id INTEGER PRIMARY KEY, text TEXT NOT NULL)")
        self._db.execute(
            "CREATE TABLE IF NOT EXISTS notifications (key TEXT PRIMARY KEY, app TEXT NOT NULL, chat TEXT, text TEXT, "
            "ts TEXT NOT NULL, seen INTEGER NOT NULL DEFAULT 0)"
        )
        self._db.commit()

    # ---- notificaciones (para que un reinicio del hub no las olvide)

    def save_notification(self, n) -> None:
        with self._lock:
            self._db.execute(
                "INSERT OR REPLACE INTO notifications (key, app, chat, text, ts, seen) VALUES (?, ?, ?, ?, ?, ?)",
                (n.key, n.app, n.chat, n.text, n.ts.isoformat(), int(n.seen)),
            )
            self._db.commit()

    def load_notifications(self) -> list:
        with self._lock:
            rows = self._db.execute("SELECT key, app, chat, text, ts, seen FROM notifications").fetchall()
        out = []
        for k, app, chat, text, ts, seen in rows:
            try:
                out.append(Notification(app, chat, text, k, datetime.fromisoformat(ts), bool(seen)))
            except ValueError:
                continue
        return out

    def delete_notifications(self, keys: list[str]) -> None:
        with self._lock:
            self._db.executemany("DELETE FROM notifications WHERE key = ?", [(k,) for k in keys])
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

    def add_memory(self, text: str, now: datetime | None = None) -> None:
        with self._lock:
            text = text.strip()
            if text and text.lower() not in [m.lower() for m in self.memories()]:
                self._db.execute("INSERT INTO memories (text, created_at) VALUES (?, ?)", (text, (now or datetime.now()).isoformat()))
                self._db.commit()

    def memory_items(self) -> list[dict]:
        with self._lock:
            return [{"id": i, "text": t, "at": a} for i, t, a in self._db.execute("SELECT id, text, created_at FROM memories ORDER BY id")]

    def forget_memory_id(self, id: int) -> int:
        with self._lock:
            n = self._db.execute("DELETE FROM memories WHERE id = ?", (id,)).rowcount
            self._db.commit()
            return n

    # ---- hábitos (cosas que Aurora observó, siempre visibles y borrables)

    def bump_habit(self, kind: str, key: str, value: str, now: datetime) -> None:
        with self._lock:
            self._db.execute(
                "INSERT INTO habits (kind, key, value, count, last_at) VALUES (?, ?, ?, 1, ?) "
                "ON CONFLICT(kind, key, value) DO UPDATE SET count = count + 1, last_at = excluded.last_at",
                (kind, key, value, now.isoformat()),
            )
            self._db.commit()

    def best_habit(self, kind: str, key: str, min_count: int) -> str | None:
        """El valor más confirmado para esa clave, solo si llega al mínimo y no hay empate (si dudamos, no se adivina)."""
        with self._lock:
            rows = self._db.execute(
                "SELECT value, count FROM habits WHERE kind = ? AND key = ? ORDER BY count DESC, last_at DESC LIMIT 2", (kind, key)
            ).fetchall()
        if not rows or rows[0][1] < min_count or (len(rows) > 1 and rows[1][1] == rows[0][1]):
            return None
        return rows[0][0]

    def habits(self) -> list[dict]:
        with self._lock:
            return [{"id": i, "label": f"«{k}» → {v}", "count": c, "kind": kind}
                    for i, kind, k, v, c in self._db.execute("SELECT id, kind, key, value, count FROM habits ORDER BY last_at DESC")]

    def forget_habit_id(self, id: int) -> int:
        with self._lock:
            n = self._db.execute("DELETE FROM habits WHERE id = ?", (id,)).rowcount
            self._db.commit()
            return n

    def forget_habit_fragment(self, fragment: str) -> int:
        with self._lock:
            frag = _fold(fragment)
            ids = [i for i, k, v in self._db.execute("SELECT id, key, value FROM habits") if frag and (frag in _fold(k) or frag in _fold(v))]
            for i in ids:
                self._db.execute("DELETE FROM habits WHERE id = ?", (i,))
            self._db.commit()
            return len(ids)

    def prune_habits(self, before: datetime, cap: int) -> None:
        with self._lock:
            self._db.execute("DELETE FROM habits WHERE last_at < ?", (before.isoformat(),))
            self._db.execute("DELETE FROM habits WHERE id NOT IN (SELECT id FROM habits ORDER BY last_at DESC LIMIT ?)", (cap,))
            self._db.commit()

    def forget_everything(self) -> int:
        """Borra todo lo aprendido (datos y hábitos) y dice cuántas cosas eran."""
        with self._lock:
            n = self._db.execute("DELETE FROM memories").rowcount + self._db.execute("DELETE FROM habits").rowcount
            self._db.commit()
            return n

    def memories(self) -> list[str]:
        with self._lock:
            return [t for (t,) in self._db.execute("SELECT text FROM memories ORDER BY id")]

    def forget_memory(self, fragment: str) -> int:
        with self._lock:
            frag = _fold(fragment)
            ids = [i for i, t in self._db.execute("SELECT id, text FROM memories") if frag and frag in _fold(t)]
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
