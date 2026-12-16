import sqlite3
import threading
import unicodedata
from dataclasses import dataclass
from datetime import datetime, timedelta

from .inbox import Notification


def _fold(s: str) -> str:
    """Minúsculas y sin acentos: «olvida lo de mamá» debe encontrar «mama»."""
    return "".join(c for c in unicodedata.normalize("NFD", s.strip().lower()) if unicodedata.category(c) != "Mn")


@dataclass
class Reminder:
    id: int
    text: str
    due: datetime
    repeat: str | None = None   # None = una sola vez; ver scheduler.next_due


class Store:
    def __init__(self, path: str):
        self._lock = threading.RLock()  # el hilo de recordatorios y las peticiones comparten la conexión
        self._db = sqlite3.connect(path, check_same_thread=False)
        self._db.execute(
            "CREATE TABLE IF NOT EXISTS reminders ("
            "id INTEGER PRIMARY KEY, text TEXT NOT NULL, due TEXT NOT NULL, done INTEGER DEFAULT 0)"
        )
        if "repeat" not in [r[1] for r in self._db.execute("PRAGMA table_info(reminders)")]:
            self._db.execute("ALTER TABLE reminders ADD COLUMN repeat TEXT")   # migración aditiva
        self._db.execute("CREATE TABLE IF NOT EXISTS activity (id INTEGER PRIMARY KEY, at TEXT NOT NULL, text TEXT NOT NULL)")
        self._db.execute("CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        self._db.execute("CREATE TABLE IF NOT EXISTS tasks (id INTEGER PRIMARY KEY, text TEXT NOT NULL, done_at TEXT)")
        self._db.execute("CREATE TABLE IF NOT EXISTS memories (id INTEGER PRIMARY KEY, text TEXT NOT NULL)")
        if "created_at" not in [r[1] for r in self._db.execute("PRAGMA table_info(memories)")]:
            self._db.execute("ALTER TABLE memories ADD COLUMN created_at TEXT")   # migración aditiva: la base anterior sigue válida
        self._db.execute(
            "CREATE TABLE IF NOT EXISTS habits (id INTEGER PRIMARY KEY, kind TEXT NOT NULL, key TEXT NOT NULL, value TEXT NOT NULL, "
            "count INTEGER NOT NULL DEFAULT 0, last_at TEXT NOT NULL, UNIQUE(kind, key, value))"
        )
        self._db.execute("CREATE TABLE IF NOT EXISTS notes (id INTEGER PRIMARY KEY, text TEXT NOT NULL)")
        if "created_at" not in [r[1] for r in self._db.execute("PRAGMA table_info(notes)")]:
            self._db.execute("ALTER TABLE notes ADD COLUMN created_at TEXT")   # migración aditiva
        if "day" not in [r[1] for r in self._db.execute("PRAGMA table_info(tasks)")]:
            self._db.execute("ALTER TABLE tasks ADD COLUMN day TEXT")   # migración aditiva: «para hoy», «para el viernes»
        # recados del túnel con Duet ya atendidos (por id de bloque de Notion): revisar dos veces no repite nada
        self._db.execute("CREATE TABLE IF NOT EXISTS tunnel (block TEXT PRIMARY KEY, digest TEXT NOT NULL, at TEXT NOT NULL, "
                         "kind TEXT NOT NULL, outcome TEXT NOT NULL)")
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

    # ---- bitácora (30 días)

    def add_activity(self, text: str, now: datetime) -> None:
        with self._lock:
            self._db.execute("DELETE FROM activity WHERE at < ?", ((now - timedelta(days=30)).isoformat(),))
            self._db.execute("INSERT INTO activity (at, text) VALUES (?, ?)", (now.isoformat(), text[:300]))
            self._db.commit()

    def activity(self, since: datetime | None = None) -> list[tuple[str, datetime]]:
        with self._lock:
            rows = self._db.execute("SELECT text, at FROM activity WHERE at >= ? ORDER BY id",
                                    (since.isoformat() if since else "",)).fetchall()
        return [(t, datetime.fromisoformat(at)) for t, at in rows]

    def copy_to(self, path) -> None:
        """Copia consistente aunque el hub esté escribiendo."""
        target = sqlite3.connect(path)
        try:
            with self._lock:
                self._db.backup(target)
        finally:
            target.close()

    def add_note(self, text: str, now: datetime | None = None) -> None:
        with self._lock:
            if text.strip():
                self._db.execute("INSERT INTO notes (text, created_at) VALUES (?, ?)", (text.strip(), (now or datetime.now()).isoformat()))
                self._db.commit()

    def notes(self, limit: int = 30, find: str = "") -> list[str]:
        """Las últimas notas con su día, o las que contengan [find]."""
        with self._lock:
            rows = self._db.execute("SELECT text, created_at FROM notes ORDER BY id DESC").fetchall()
        wanted = find.strip().casefold()
        picked = [(t, at) for t, at in rows if wanted in t.casefold()][:limit]
        return [f"{datetime.fromisoformat(at):%d/%m/%Y}: {t}" if at else t for t, at in reversed(picked)]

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
            self._db.execute("DELETE FROM activity")
            self._db.execute("DELETE FROM settings WHERE key = 'conversation'")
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
        return self._reminders("done = 0")

    def due_reminders(self, now: datetime) -> list[Reminder]:
        return self._reminders("done = 0 AND due <= ?", (now.isoformat(),))

    def _reminders(self, where: str, args: tuple = ()) -> list[Reminder]:
        with self._lock:
            rows = self._db.execute(f"SELECT id, text, due, repeat FROM reminders WHERE {where} ORDER BY due", args).fetchall()
            return [Reminder(i, t, datetime.fromisoformat(d), r) for i, t, d, r in rows]

    def reminder(self, id: int) -> Reminder | None:
        found = self._reminders("done = 0 AND id = ?", (id,))
        return found[0] if found else None

    def add_reminder(self, text: str, due: datetime, repeat: str | None = None) -> int:
        with self._lock:
            cur = self._db.execute("INSERT INTO reminders (text, due, repeat) VALUES (?, ?, ?)", (text, due.isoformat(), repeat))
            self._db.commit()
            return cur.lastrowid

    def update_reminder(self, id: int, text: str, due: datetime, repeat: str | None) -> None:
        with self._lock:
            self._db.execute("UPDATE reminders SET text = ?, due = ?, repeat = ? WHERE id = ?", (text, due.isoformat(), repeat, id))
            self._db.commit()

    def delete_reminders(self, ids: list[int]) -> None:
        with self._lock:
            self._db.executemany("DELETE FROM reminders WHERE id = ?", [(i,) for i in ids])
            self._db.commit()

    def mark_done(self, id: int) -> None:
        with self._lock:
            self._db.execute("UPDATE reminders SET done = 1 WHERE id = ?", (id,))
            self._db.commit()

    # ---- ajustes sueltos (hora del resumen, alarmas que ya tiene el teléfono…)

    def setting(self, key: str, default: str = "") -> str:
        with self._lock:
            row = self._db.execute("SELECT value FROM settings WHERE key = ?", (key,)).fetchone()
            return row[0] if row else default

    def set_setting(self, key: str, value: str) -> None:
        with self._lock:
            self._db.execute("INSERT OR REPLACE INTO settings (key, value) VALUES (?, ?)", (key, value))
            self._db.commit()

    # ---- pendientes (cosas por hacer, sin hora)

    def add_task(self, text: str, day: str | None = None) -> int:
        with self._lock:
            cur = self._db.execute("INSERT INTO tasks (text, day) VALUES (?, ?)", (text, day or None))
            self._db.commit()
            return cur.lastrowid

    def tasks(self) -> list[tuple[int, str]]:
        with self._lock:
            return self._db.execute("SELECT id, text FROM tasks WHERE done_at IS NULL ORDER BY id").fetchall()

    def task_days(self) -> dict[int, str]:
        """Pendientes sin hacer que tienen día (AAAA-MM-DD)."""
        with self._lock:
            return dict(self._db.execute("SELECT id, day FROM tasks WHERE done_at IS NULL AND day IS NOT NULL"))

    def task(self, id: int) -> str | None:
        with self._lock:
            row = self._db.execute("SELECT text FROM tasks WHERE id = ? AND done_at IS NULL", (id,)).fetchone()
            return row[0] if row else None

    def delete_tasks(self, ids: list[int]) -> int:
        with self._lock:
            n = sum(self._db.execute("DELETE FROM tasks WHERE id = ?", (i,)).rowcount for i in ids)
            self._db.commit()
            return n

    def find_notes(self, find: str) -> list[tuple[int, str]]:
        """(id, texto) de las notas que contienen [find], sin importar acentos ni mayúsculas."""
        wanted = _fold(find)
        with self._lock:
            rows = self._db.execute("SELECT id, text FROM notes ORDER BY id").fetchall()
        return [(i, t) for i, t in rows if wanted and wanted in _fold(t)]

    def delete_notes(self, ids: list[int]) -> int:
        with self._lock:
            n = sum(self._db.execute("DELETE FROM notes WHERE id = ?", (i,)).rowcount for i in ids)
            self._db.commit()
            return n

    # ---- túnel con Duet

    def tunnel_seen(self, block: str) -> tuple[str, str] | None:
        """(huella del texto, resultado) de un recado ya atendido, o None si es nuevo."""
        with self._lock:
            row = self._db.execute("SELECT digest, outcome FROM tunnel WHERE block = ?", (block,)).fetchone()
            return (row[0], row[1]) if row else None

    def tunnel_mark(self, block: str, digest: str, kind: str, outcome: str, now: datetime) -> None:
        with self._lock:
            self._db.execute("INSERT OR REPLACE INTO tunnel (block, digest, at, kind, outcome) VALUES (?, ?, ?, ?, ?)",
                             (block, digest, now.isoformat(), kind, outcome[:300]))
            self._db.commit()

    def complete_task(self, id: int, now: datetime) -> str | None:
        """Palomea un pendiente y devuelve su texto, o None si no existe o ya estaba hecho."""
        with self._lock:
            row = self._db.execute("SELECT text FROM tasks WHERE id = ? AND done_at IS NULL", (id,)).fetchone()
            if row is None:
                return None
            self._db.execute("UPDATE tasks SET done_at = ? WHERE id = ?", (now.isoformat(), id))
            self._db.commit()
            return row[0]
