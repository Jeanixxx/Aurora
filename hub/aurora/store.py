import logging
import sqlite3
import threading
import unicodedata
from contextlib import contextmanager
from contextvars import ContextVar
from dataclasses import dataclass
from datetime import datetime, timedelta

from . import hazlo
from .inbox import Notification
from .when import fecha, momento
from .ops import Ops

WIP = 3   # pendientes «en curso» a la vez (pantalla y voz respetan lo mismo)
TOP = 3   # «Mis 3 de hoy»
NOTE_ORDER = "COALESCE(pos, id) DESC, id DESC"   # 0.27: el orden que eligió la persona; sin elegir, la más nueva arriba
TASK_ALARM = 1_000_000_000   # id de alarma de un pendiente con hora: no choca con los de recordatorios y cabe en un Int de Android


# 0.27: desde dónde llegó un cambio, para el historial de cada cosa. La API lo fija por petición; por omisión, la pantalla.
ORIGEN: ContextVar[str] = ContextVar("origen", default="pantalla")
# 0.34: en un turno de voz, (lo que dijo la persona, si el turno ya leyó algo de fuera): de ahí se sabe si un pendiente es suyo
DICHO: ContextVar[tuple[str, bool] | None] = ContextVar("dicho", default=None)
ORIGENES = {"voz": "por voz", "pantalla": "en la pantalla", "sin_conexion": "en el teléfono sin conexión", "duet": "desde Duet",
            "programa": "solo (el programa)", "mcp": "desde otra IA (MCP)"}
HISTORY_DAYS, HISTORY_CAP = 180, 5000
LISTAS = frozenset({"compras"})
# columnas de un pendiente, en el orden que lee _task_dict
TASK_COLS = "id, text, day, time, dur, note, top, status, done_at, updated_at, list, qty, aisle, tienda, suggested"   # listas con su propio filtro dentro de Pendientes


@contextmanager
def origen(name: str):
    """Lo que se cambie dentro cuenta como hecho desde [name] (voz, sin_conexion, duet…)."""
    token = ORIGEN.set(name)
    try:
        yield
    finally:
        ORIGEN.reset(token)


@contextmanager
def dicho(text: str, fuera: bool = False):
    token = DICHO.set((text, fuera))
    try:
        yield
    finally:
        DICHO.reset(token)


class Limit(ValueError):
    """Una regla de la agenda no deja hacerlo (3 en curso, 3 prioridades). El texto es para el usuario."""


def _fold(s: str) -> str:
    """Minúsculas y sin acentos: «olvida lo de mamá» debe encontrar «mama»."""
    return "".join(c for c in unicodedata.normalize("NFD", s.strip().lower()) if unicodedata.category(c) != "Mn")


@dataclass
class Reminder:
    id: int
    text: str
    due: datetime
    repeat: str | None = None   # None = una sola vez; ver scheduler.next_due
    overdue: bool = False       # ya sonó y nadie lo marcó hecho: «vencido sin hacer» (nunca se tacha solo)
    dur: int | None = None      # minutos (0.24): alto del evento en el calendario; None = 30 al dibujarlo
    note: str | None = None     # detalle opcional para la tarjeta del calendario
    updated_at: str | None = None   # última vez que el usuario lo cambió (para resolver choques al reconectar)


class Store:
    def __init__(self, path: str, now=datetime.now):
        self._lock = threading.RLock()  # el hilo de recordatorios y las peticiones comparten la conexión
        self._now = now
        self.al_olvidar: list = []   # 0.34: quien recuerde algo suyo en memoria se apunta aquí para «olvida todo»
        self.ops = Ops()   # lo que cambió en el turno: la API lo limpia antes y lo lee después (ver ops.py)
        self._db = sqlite3.connect(path, check_same_thread=False, timeout=10)
        self._lote: int | None = None   # 0.34: el hilo que tiene un lote abierto, y los pendientes nuevos que esperan a que cierre
        self._nuevas: list[int] = []
        self._depth = 0   # >0: dentro de un lote (batch): los cambios se guardan juntos al final, todo o nada
        try:
            # WAL: escribir ya no bloquea a quien lee y cada cambio cuesta mucho menos disco; NORMAL es seguro con WAL
            # (un apagón puede perder el último instante, nunca corromper la base). Se queda grabado en el archivo.
            self._db.execute("PRAGMA journal_mode=WAL")
            self._db.execute("PRAGMA synchronous=NORMAL")
            self._db.execute("PRAGMA journal_size_limit=1048576")   # 0.35: el diario vuelve a 1 MB en vez de quedarse del tamaño más grande
        except sqlite3.Error:
            logging.warning("La base no aceptó el modo WAL; sigue en el modo anterior", exc_info=True)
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
        if "status" not in [r[1] for r in self._db.execute("PRAGMA table_info(tasks)")]:
            self._db.execute("ALTER TABLE tasks ADD COLUMN status TEXT")   # migración aditiva: columna del tablero (todo/doing)
        # archivo oculto de notificaciones: memoria de largo plazo que Aurora consulta solo cuando la pregunta lo necesita
        self._db.execute("CREATE TABLE IF NOT EXISTS notif_archive (key TEXT PRIMARY KEY, app TEXT NOT NULL, chat TEXT, "
                         "text TEXT, ts TEXT NOT NULL)")
        # contactos prioritarios de WhatsApp (y otros chats): cuando escriben, Aurora avisa
        self._db.execute("CREATE TABLE IF NOT EXISTS priority_contacts (name TEXT PRIMARY KEY, added_at TEXT NOT NULL)")
        self._db.execute(
            "CREATE TABLE IF NOT EXISTS notifications (key TEXT PRIMARY KEY, app TEXT NOT NULL, chat TEXT, text TEXT, "
            "ts TEXT NOT NULL, seen INTEGER NOT NULL DEFAULT 0)"
        )
        # 0.24 (interfaz nueva): duración, detalle, hora de pendientes, «Mis 3», notas fijadas y cuándo cambió cada cosa.
        # Todo aditivo: una base vieja se abre igual y una versión anterior del hub sigue leyéndola.
        for table, column, kind in (("reminders", "dur", "INTEGER"), ("reminders", "note", "TEXT"), ("reminders", "updated_at", "TEXT"),
                                    ("reminders", "done_at", "TEXT"),
                                    ("tasks", "time", "TEXT"), ("tasks", "dur", "INTEGER"), ("tasks", "note", "TEXT"),
                                    ("tasks", "top", "INTEGER NOT NULL DEFAULT 0"), ("tasks", "updated_at", "TEXT"), ("tasks", "rang", "TEXT"),
                                    ("notes", "pin", "INTEGER NOT NULL DEFAULT 0"), ("notes", "updated_at", "TEXT")):
            if column not in [r[1] for r in self._db.execute(f"PRAGMA table_info({table})")]:
                self._db.execute(f"ALTER TABLE {table} ADD COLUMN {column} {kind}")
        # 0.25: índices para lo que se consulta seguido (recordatorios cada 15 s, el archivo de avisos en cada aviso).
        # Solo aceleran: una versión anterior del hub abre la base igual.
        # 0.27: lista de un pendiente (compras), orden de las notas, historial de cada cosa y pares que la persona dijo
        # que son distintos. Todo aditivo: una base vieja se abre igual y una versión anterior del hub sigue leyéndola.
        for table, column, kind in (("tasks", "list", "TEXT"), ("notes", "pos", "REAL")):
            if column not in [r[1] for r in self._db.execute(f"PRAGMA table_info({table})")]:
                self._db.execute(f"ALTER TABLE {table} ADD COLUMN {column} {kind}")
        # 0.28: lista de compras completa: cantidad, pasillo, tienda y cuándo se limpió de «comprados» (no se borra: queda
        # para «lo de siempre» y el historial). Aditivo: una base vieja se abre igual y un hub anterior la sigue leyendo.
        for column in ("qty", "aisle", "tienda", "cleared_at"):
            if column not in [r[1] for r in self._db.execute("PRAGMA table_info(tasks)")]:
                self._db.execute(f"ALTER TABLE tasks ADD COLUMN {column} TEXT")
        if "grupo" not in [r[1] for r in self._db.execute("PRAGMA table_info(notifications)")]:
            self._db.execute("ALTER TABLE notifications ADD COLUMN grupo INTEGER NOT NULL DEFAULT 0")   # 0.34: ¿es el chat de un grupo?
        # 0.34: fecha sugerida por Aurora (1) o «sin fecha» a propósito (2); y aparte, de quién es el texto de cada cosa y el
        # mensaje que se le dejó redactado ([de]: huella del texto para el que se redactó). Aditivo, como todo lo anterior.
        if "suggested" not in [r[1] for r in self._db.execute("PRAGMA table_info(tasks)")]:
            self._db.execute("ALTER TABLE tasks ADD COLUMN suggested INTEGER")
        self._db.execute("CREATE TABLE IF NOT EXISTS hazlo (kind TEXT NOT NULL, item INTEGER NOT NULL, ajeno INTEGER NOT NULL, "
                         "de TEXT, borrador TEXT, PRIMARY KEY (kind, item))")
        self._db.execute("CREATE TABLE IF NOT EXISTS changes (id INTEGER PRIMARY KEY, at TEXT NOT NULL, kind TEXT NOT NULL, "
                         "item INTEGER NOT NULL, what TEXT NOT NULL, origin TEXT NOT NULL)")
        self._db.execute("CREATE TABLE IF NOT EXISTS dup_distinct (key TEXT PRIMARY KEY, at TEXT NOT NULL)")
        for name, sql in (("idx_changes_item", "changes (kind, item)"), ("idx_reminders_done_due", "reminders (done, due)"), ("idx_tasks_done", "tasks (done_at)"),
                          ("idx_archive_ts", "notif_archive (ts)"), ("idx_activity_at", "activity (at)")):
            self._db.execute(f"CREATE INDEX IF NOT EXISTS {name} ON {sql}")
        self._de_quien_eran()
        self._commit()
        self._archived = 0   # altas al archivo desde el último recorte
        self._logged = 0     # cambios anotados desde el último recorte del historial
        self.on_task = None   # 0.34: se llama con el id de cada pendiente nuevo sin fecha (hazlo.Hazlo.propone)

    # ---- lotes: varios cambios que se guardan juntos (o ninguno)

    def _commit(self) -> None:
        if self._depth == 0:
            self._db.commit()

    def _rollback(self) -> None:
        if self._depth == 0:
            self._db.rollback()

    @contextmanager
    def batch(self):
        """Todo lo de adentro se guarda junto al final; si algo falla o el hub se apaga a la mitad, no queda nada a medias."""
        with self._lock:
            outer = self._depth == 0
            if outer:
                if self._db.in_transaction:
                    self._db.commit()
                self._db.execute("BEGIN")
                self._lote, self._nuevas = threading.get_ident(), []
            self._depth += 1
            try:
                yield self
            except BaseException:
                self._depth -= 1
                if outer:
                    self._db.rollback()
                    self._lote, self._nuevas = None, []
                raise
            self._depth -= 1
            if outer:
                self._db.commit()
                self._lote, nuevas, self._nuevas = None, self._nuevas, []
        for id in nuevas if outer else ():   # ya sin el candado: hazlo toma el suyo y luego este, nunca al revés
            self._sin_fecha(id)

    @contextmanager
    def step(self):
        """Dentro de un lote: un paso que, si falla, se deshace solo él (los anteriores se quedan)."""
        with self._lock:
            self._db.execute("SAVEPOINT paso")
            try:
                yield self
            except BaseException:
                self._db.execute("ROLLBACK TO paso")
                self._db.execute("RELEASE paso")
                raise
            self._db.execute("RELEASE paso")

    def quick_check(self) -> str:
        """«ok» si la base está sana; si no, lo que SQLite encontró (para el registro)."""
        with self._lock:
            try:
                rows = self._db.execute("PRAGMA quick_check").fetchall()
            except sqlite3.Error as e:
                return str(e)
        return "; ".join(r[0] for r in rows[:5])

    def _stamp(self) -> str:
        return self._now().isoformat(timespec="seconds")

    # ---- notificaciones (para que un reinicio del hub no las olvide)

    def save_notification(self, n) -> None:
        with self._lock:
            self._db.execute(
                "INSERT OR REPLACE INTO notifications (key, app, chat, text, ts, seen, grupo) VALUES (?, ?, ?, ?, ?, ?, ?)",
                (n.key, n.app, n.chat, n.text, n.ts.isoformat(), int(n.seen), int(n.group)),
            )
            self._commit()

    def load_notifications(self) -> list:
        with self._lock:
            rows = self._db.execute("SELECT key, app, chat, text, ts, seen, grupo FROM notifications").fetchall()
        out = []
        for k, app, chat, text, ts, seen, grupo in rows:
            try:
                out.append(Notification(app, chat, text, k, datetime.fromisoformat(ts), bool(seen), bool(grupo)))
            except ValueError:
                continue
        return out

    def delete_notifications(self, keys: list[str]) -> None:
        with self._lock:
            self._db.executemany("DELETE FROM notifications WHERE key = ?", [(k,) for k in keys])
            self._commit()

    # ---- bitácora (30 días)

    def add_activity(self, text: str, now: datetime) -> None:
        with self._lock:
            self._db.execute("DELETE FROM activity WHERE at < ?", ((now - timedelta(days=30)).isoformat(),))
            self._db.execute("INSERT INTO activity (at, text) VALUES (?, ?)", (now.isoformat(), text[:300]))
            self._commit()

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

    def add_note(self, text: str, now: datetime | None = None) -> int | None:
        """Devuelve el id de la nota nueva (None si venía vacía)."""
        with self._lock:
            if not text.strip():
                return None
            cur = self._db.execute("INSERT INTO notes (text, created_at, updated_at) VALUES (?, ?, ?)",
                                   (text.strip(), (now or datetime.now()).isoformat(), self._stamp()))
            self._log("note", cur.lastrowid, f"anotada «{text.strip()[:120]}»")
            self._commit()
            self.ops.add("added", "note", cur.lastrowid)
            return cur.lastrowid

    def program_note(self, text: str, id: int | None = None) -> int:
        """0.34: una nota que escribe o completa el programa (no un turno): no se anima en la pantalla como algo que pidió."""
        with self._lock:
            if id is None:
                id = self._db.execute("INSERT INTO notes (text, created_at, updated_at) VALUES (?, ?, ?)",
                                      (text, self._now().isoformat(), self._stamp())).lastrowid
                with origen("programa"):
                    self._log("note", id, f"anotada «{text[:120]}»")
            else:
                self._db.execute("UPDATE notes SET text = ?, updated_at = ? WHERE id = ?", (text, self._stamp(), id))
            self._commit()
        return id

    def note_items(self, limit: int = 300) -> list[dict]:
        """Las notas con id, fecha y si están fijadas (las más nuevas primero)."""
        with self._lock:
            rows = self._db.execute(f"SELECT id, text, created_at, pin, updated_at FROM notes ORDER BY {NOTE_ORDER} LIMIT ?", (limit,)).fetchall()
        return [{"id": i, "text": t, "created_at": at, "pin": bool(p), "updated_at": u} for i, t, at, p, u in rows]

    def note(self, id: int) -> dict | None:
        with self._lock:
            row = self._db.execute("SELECT id, text, created_at, pin, updated_at FROM notes WHERE id = ?", (id,)).fetchone()
        return None if row is None else {"id": row[0], "text": row[1], "created_at": row[2], "pin": bool(row[3]), "updated_at": row[4]}

    def pin_note(self, id: int, on: bool) -> bool:
        with self._lock:
            n = self._db.execute("UPDATE notes SET pin = ?, updated_at = ? WHERE id = ?", (int(bool(on)), self._stamp(), id)).rowcount
            if n:
                self._log("note", id, "fijada" if on else "desfijada")
            self._commit()
        if n:
            self.ops.add("changed", "note", id)
        return n > 0

    def note_to_task(self, id: int) -> int | None:
        """«Hacer pendiente»: crea el pendiente sin fecha y borra la nota, todo o nada. Devuelve el id del pendiente."""
        with self._lock:
            row = self._db.execute("SELECT text FROM notes WHERE id = ?", (id,)).fetchone()
            if row is None:
                return None
            try:
                cur = self._db.execute("INSERT INTO tasks (text, updated_at) VALUES (?, ?)", (row[0][:300], self._stamp()))
                self._db.execute("DELETE FROM notes WHERE id = ?", (id,))
                self._log("note", id, f"pasada a pendientes «{row[0][:120]}»")
                self._log("task", cur.lastrowid, f"creado desde una nota «{row[0][:120]}», sin fecha")
                self._nace("task", cur.lastrowid, row[0][:300], nota=id)
                self._commit()
            except sqlite3.Error:
                self._rollback()
                raise
        self.ops.add("deleted", "note", id)
        self.ops.add("added", "task", cur.lastrowid)
        self._sin_fecha(cur.lastrowid)
        return cur.lastrowid

    def notes(self, limit: int = 30, find: str = "") -> list[str]:
        """Las últimas notas con su día, o las que contengan [find]."""
        with self._lock:
            if find.strip():
                rows = self._db.execute("SELECT text, created_at FROM notes ORDER BY id DESC").fetchall()
            else:
                rows = self._db.execute("SELECT text, created_at FROM notes ORDER BY id DESC LIMIT ?", (max(0, limit),)).fetchall()
        wanted = find.strip().casefold()
        picked = [(t, at) for t, at in rows if wanted in t.casefold()][:limit]
        return [f"{datetime.fromisoformat(at):%d/%m/%Y}: {t}" if at else t for t, at in reversed(picked)]

    def add_memory(self, text: str, now: datetime | None = None) -> None:
        with self._lock:
            text = text.strip()
            if text and text.lower() not in [m.lower() for m in self.memories()]:
                self._db.execute("INSERT INTO memories (text, created_at) VALUES (?, ?)", (text, (now or datetime.now()).isoformat()))
                self._commit()

    def memory_items(self) -> list[dict]:
        with self._lock:
            return [{"id": i, "text": t, "at": a} for i, t, a in self._db.execute("SELECT id, text, created_at FROM memories ORDER BY id")]

    def forget_memory_id(self, id: int) -> int:
        with self._lock:
            n = self._db.execute("DELETE FROM memories WHERE id = ?", (id,)).rowcount
            self._commit()
            return n

    # ---- hábitos (cosas que Aurora observó, siempre visibles y borrables)

    def bump_habit(self, kind: str, key: str, value: str, now: datetime) -> None:
        with self._lock:
            self._db.execute(
                "INSERT INTO habits (kind, key, value, count, last_at) VALUES (?, ?, ?, 1, ?) "
                "ON CONFLICT(kind, key, value) DO UPDATE SET count = count + 1, last_at = excluded.last_at",
                (kind, key, value, now.isoformat()),
            )
            self._commit()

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
            self._commit()
            return n

    def forget_habit_fragment(self, fragment: str) -> int:
        with self._lock:
            frag = _fold(fragment)
            ids = [i for i, k, v in self._db.execute("SELECT id, key, value FROM habits") if frag and (frag in _fold(k) or frag in _fold(v))]
            for i in ids:
                self._db.execute("DELETE FROM habits WHERE id = ?", (i,))
            self._commit()
            return len(ids)

    def prune_habits(self, before: datetime, cap: int) -> None:
        with self._lock:
            self._db.execute("DELETE FROM habits WHERE last_at < ?", (before.isoformat(),))
            self._db.execute("DELETE FROM habits WHERE id NOT IN (SELECT id FROM habits ORDER BY last_at DESC LIMIT ?)", (cap,))
            self._commit()

    def forget_everything(self) -> int:
        """Borra todo lo aprendido (datos y hábitos) y dice cuántas cosas eran. 0.34: también los avisos guardados, no solo su archivo,
        y sin dejar rastro en el archivo de la base. La agenda (pendientes, recordatorios, notas) se queda."""
        with self._lock:
            self._db.execute("PRAGMA secure_delete=ON")   # lo borrado se sobrescribe con ceros
            self._db.execute("DELETE FROM notifications")
            self._db.execute("DELETE FROM activity")
            self._db.execute("DELETE FROM settings WHERE key IN ('conversation', 'bloqueos')")
            self._db.execute("DELETE FROM notif_archive")
            n = self._db.execute("DELETE FROM memories").rowcount + self._db.execute("DELETE FROM habits").rowcount
            self._commit()
            if not self._depth:
                self._db.execute("PRAGMA wal_checkpoint(TRUNCATE)").fetchall()   # el diario también guardaba lo de antes
        for olvida in self.al_olvidar:   # ya sin el candado: cada uno toma el suyo y luego este
            olvida()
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
            self._commit()
            return len(ids)

    def pending_reminders(self) -> list[Reminder]:
        return self._reminders("done = 0")

    def due_reminders(self, now: datetime) -> list[Reminder]:
        return self._reminders("done = 0 AND due <= ?", (now.isoformat(),))

    def _reminders(self, where: str, args: tuple = ()) -> list[Reminder]:
        with self._lock:
            rows = self._db.execute(f"SELECT id, text, due, repeat, done, dur, note, updated_at FROM reminders WHERE {where} ORDER BY due",
                                    args).fetchall()
            return [Reminder(i, t, datetime.fromisoformat(d), r, done == 2, du, n, u) for i, t, d, r, done, du, n, u in rows]

    def done_reminders(self, since: datetime) -> list[dict]:
        """Los marcados hechos desde [since] (para verlos tachados en el calendario y poder reabrirlos)."""
        with self._lock:
            rows = self._db.execute("SELECT id, text, due, repeat, dur, note, updated_at, done_at FROM reminders "
                                    "WHERE done = 1 AND done_at >= ? ORDER BY due", (since.isoformat(),)).fetchall()
        return [{"id": i, "text": t, "due": d, "repeat": r, "dur": du, "note": n or "", "updated_at": u, "done_at": at, "done": True}
                for i, t, d, r, du, n, u, at in rows]

    def reopen_reminder(self, id: int, now: datetime) -> str | None:
        """Lo vuelve a abrir: pendiente si su hora no ha pasado, «vencido sin hacer» si ya pasó (así no suena de golpe)."""
        with self._lock:
            row = self._db.execute("SELECT text, due FROM reminders WHERE id = ? AND done = 1", (id,)).fetchone()
            if row is None:
                return None
            state = 0 if row[1] > now.isoformat() else 2
            self._db.execute("UPDATE reminders SET done = ?, done_at = NULL, updated_at = ? WHERE id = ?", (state, self._stamp(), id))
            self._log("reminder", id, "reabierto")
            self._commit()
        self.ops.add("reopened", "reminder", id)
        return row[0]

    def set_reminder_details(self, id: int, dur: int | None = None, note: str | None = None) -> bool:
        with self._lock:
            n = self._db.execute("UPDATE reminders SET dur = COALESCE(?, dur), note = COALESCE(?, note), updated_at = ? WHERE id = ?",
                                 (dur, note, self._stamp(), id)).rowcount
            self._commit()
        return n > 0

    def reminder(self, id: int) -> Reminder | None:
        """Pendiente o vencido sin hacer (los dos se pueden cambiar, borrar o marcar hechos)."""
        found = self._reminders("done IN (0, 2) AND id = ?", (id,))
        return found[0] if found else None

    def overdue_reminders(self) -> list[Reminder]:
        """Los que ya sonaron y nadie marcó hechos. Se quedan a la vista hasta que el usuario diga «hecho» o los borre."""
        return self._reminders("done = 2")

    def mark_overdue(self, id: int) -> None:
        with self._lock:
            if self._db.execute("UPDATE reminders SET done = 2 WHERE id = ? AND done = 0", (id,)).rowcount:
                with origen("programa"):
                    self._log("reminder", id, "sonó y quedó vencido sin hacer")
            self._commit()

    def complete_reminder(self, id: int) -> str | None:
        """Lo marca hecho (pendiente o vencido) y devuelve su texto; None si no existe o ya estaba hecho."""
        with self._lock:
            row = self._db.execute("SELECT text FROM reminders WHERE id = ? AND done IN (0, 2)", (id,)).fetchone()
            if row is None:
                return None
            self._db.execute("UPDATE reminders SET done = 1, done_at = ?, updated_at = ? WHERE id = ?", (self._stamp(), self._stamp(), id))
            self._log("reminder", id, f"marcado hecho «{row[0][:120]}»")
            self._commit()
        self.ops.add("done", "reminder", id)
        return row[0]

    def complete_overdue_text(self, text: str) -> bool:
        """El botón «Hecho» de la notificación solo manda el texto: se marca el vencido más reciente con ese texto."""
        wanted = text.strip().casefold()
        with self._lock:
            for i, t in self._db.execute("SELECT id, text FROM reminders WHERE done = 2 ORDER BY due DESC").fetchall():
                if t.strip().casefold() == wanted:
                    self._db.execute("UPDATE reminders SET done = 1, done_at = ?, updated_at = ? WHERE id = ?", (self._stamp(), self._stamp(), i))
                    self._log("reminder", i, f"marcado hecho desde la notificación «{t[:120]}»")
                    self._commit()
                    return True
        return False

    def add_reminder(self, text: str, due: datetime, repeat: str | None = None, dur: int | None = None, note: str | None = None) -> int:
        with self._lock:
            cur = self._db.execute("INSERT INTO reminders (text, due, repeat, dur, note, updated_at) VALUES (?, ?, ?, ?, ?, ?)",
                                   (text, due.isoformat(), repeat, dur, note, self._stamp()))
            self._log("reminder", cur.lastrowid, f"creado «{text[:120]}» para el {momento(due)}" + (" (se repite)" if repeat else ""))
            self._nace("reminder", cur.lastrowid, text)
            self._commit()
        self.ops.add("added", "reminder", cur.lastrowid)
        return cur.lastrowid

    def update_reminder(self, id: int, text: str, due: datetime, repeat: str | None, record: bool = True) -> None:
        """[record]=False cuando lo mueve el programa (un recordatorio que se repite pasa a su siguiente vez): no es un cambio del usuario."""
        with self._lock:
            # cambiarle la hora a uno vencido lo vuelve pendiente
            old = self._db.execute("SELECT text, due FROM reminders WHERE id = ?", (id,)).fetchone()
            if record:
                self._db.execute("UPDATE reminders SET text = ?, due = ?, repeat = ?, done = 0, updated_at = ? WHERE id = ?",
                                 (text, due.isoformat(), repeat, self._stamp(), id))
                if old is not None:
                    parts = []
                    if old[0] != text:
                        parts.append(f"texto de «{old[0][:80]}» a «{text[:80]}»")
                    if old[1] != due.isoformat():
                        parts.append(f"movido al {momento(due)}")
                    if parts:
                        self._log("reminder", id, f"cambiado «{text[:80]}»: " + "; ".join(parts))
            else:
                self._db.execute("UPDATE reminders SET text = ?, due = ?, repeat = ?, done = 0 WHERE id = ?", (text, due.isoformat(), repeat, id))
            if old is not None and old[0] != text:   # 0.34: el texto nuevo puede no ser de la persona
                self._nace("reminder", id, text)
            self._commit()
        if record:
            self.ops.add("changed", "reminder", id, day=due.date().isoformat(), time=f"{due:%H:%M}")

    def delete_reminders(self, ids: list[int]) -> int:
        with self._lock:
            gone = []
            for i in ids:
                row = self._db.execute("SELECT text FROM reminders WHERE id = ?", (i,)).fetchone()
                if row and self._db.execute("DELETE FROM reminders WHERE id = ?", (i,)).rowcount:
                    gone.append(i)
                    self._log("reminder", i, f"borrado «{row[0][:120]}»")
            self._commit()
        for i in gone:
            self.ops.add("deleted", "reminder", i)
        return len(gone)

    def mark_done(self, id: int) -> None:
        with self._lock:
            self._db.execute("UPDATE reminders SET done = 1, done_at = ? WHERE id = ?", (self._stamp(), id))
            self._commit()

    # ---- ajustes sueltos (hora del resumen, alarmas que ya tiene el teléfono…)

    def setting(self, key: str, default: str = "") -> str:
        with self._lock:
            row = self._db.execute("SELECT value FROM settings WHERE key = ?", (key,)).fetchone()
            return row[0] if row else default

    def set_setting(self, key: str, value: str) -> None:
        with self._lock:
            self._db.execute("INSERT OR REPLACE INTO settings (key, value) VALUES (?, ?)", (key, value))
            self._commit()

    # ---- pendientes (cosas por hacer, sin hora)

    def add_task(self, text: str, day: str | None = None, time: str | None = None, dur: int | None = None, note: str | None = None,
                 list: str | None = None, qty: str | None = None, aisle: str | None = None, tienda: str | None = None, sugerir: bool = True) -> int:
        """[sugerir]=False: la persona dijo «sin fecha», así que Aurora no le propone una."""
        lst = list if list in LISTAS else None
        with self._lock:
            cur = self._db.execute("INSERT INTO tasks (text, day, time, dur, note, updated_at, list, qty, aisle, tienda, suggested) "
                                   "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                                   (text, day or None, (time or None) if day else None, dur, note, self._stamp(), lst,
                                    qty or None, aisle or None, tienda or None, None if day or sugerir else hazlo.SIN_FECHA))
            where = " en compras" + (f" ({qty})" if qty else "") if lst == "compras" else ""
            self._log("task", cur.lastrowid, f"creado «{text[:120]}»{where}, {self._cuando(day, time if day else None)}")
            self._nace("task", cur.lastrowid, text)
            self._commit()
        self.ops.add("added", "task", cur.lastrowid)
        if not day and not lst and sugerir:
            self._sin_fecha(cur.lastrowid)
        return cur.lastrowid

    def task_item(self, id: int) -> dict | None:
        """Un pendiente con todos sus datos (hecho o no)."""
        with self._lock:
            row = self._db.execute(f"SELECT {TASK_COLS} FROM tasks WHERE id = ?", (id,)).fetchone()
        return None if row is None else self._task_dict(row)

    def _task_dict(self, row) -> dict:
        i, t, d, tm, du, n, top, st, done_at, u, lst, qty, aisle, tienda, sug = row
        sug = sug == hazlo.SUGERIDA and bool(d)
        return {"id": i, "text": t, "day": d, "time": tm, "dur": du, "note": n or "", "top": bool(top),
                "status": "done" if done_at else ("doing" if st == "doing" else "todo"), "done_at": done_at, "updated_at": u,
                "list": lst, "qty": qty or "", "aisle": aisle or "", "tienda": tienda or "", "suggested": sug,
                "step": None if done_at or lst else self.ready_step("task", i, t, con_dia=bool(d) and not sug)}

    # ---- 0.34: el paso listo y la fecha que propone Aurora (hazlo.py)

    def _ajeno(self, text: str, nota: int | None = None) -> int:
        """¿El texto lo puso la persona, o llegó de fuera? Lo de voz se compara con lo que de verdad dijo en el turno."""
        source = ORIGEN.get()
        if nota is not None:   # hecho desde una nota: cuenta de dónde salió la nota
            row = self._db.execute("SELECT origin FROM changes WHERE kind = 'note' AND item = ? AND what LIKE 'anotada%' ORDER BY id DESC "
                                   "LIMIT 1", (nota,)).fetchone()
            return hazlo.PROPIO if row and row[0] in ("pantalla", "sin_conexion") else hazlo.AJENO
        if source in ("pantalla", "sin_conexion"):
            return hazlo.PROPIO
        said, fuera = DICHO.get() or ("", True)
        return hazlo.PROPIO if source == "voz" and not fuera and hazlo.lo_dijo(text, said) else hazlo.AJENO

    def _nace(self, kind: str, id: int, text: str, nota: int | None = None) -> None:
        self._db.execute("INSERT OR REPLACE INTO hazlo (kind, item, ajeno) VALUES (?, ?, ?)", (kind, id, self._ajeno(text, nota)))

    def _de_quien_eran(self) -> None:
        """Lo apuntado antes de la 0.34: según el historial. Sin historial no se sabe, y entonces cuenta como de fuera."""
        for kind, table, abierto in (("task", "tasks", "done_at IS NULL"), ("reminder", "reminders", "done IN (0, 2)")):
            self._db.execute(f"DELETE FROM hazlo WHERE kind = ? AND item NOT IN (SELECT id FROM {table})", (kind,))
            self._db.execute(
                f"INSERT OR IGNORE INTO hazlo (kind, item, ajeno) SELECT ?, t.id, CASE (SELECT origin FROM changes WHERE kind = ? AND "
                "item = t.id AND what LIKE 'creado%' ORDER BY id DESC LIMIT 1) WHEN 'pantalla' THEN 0 WHEN 'sin_conexion' THEN 0 "
                f"WHEN 'voz' THEN 2 ELSE 1 END FROM {table} t WHERE {abierto}", (kind, kind))

    def ready_step(self, kind: str, id: int, text: str, con_dia: bool = True) -> dict | None:
        """El botón listo de un pendiente o recordatorio (ver hazlo.paso). Se saca del texto cada vez: si cambia, cambia."""
        with self._lock:
            row = self._db.execute("SELECT ajeno, de, borrador FROM hazlo WHERE kind = ? AND item = ?", (kind, id)).fetchone()
        ajeno, de, body = row or (hazlo.AJENO, None, None)
        return hazlo.paso(text, ajeno, body if body and de == hazlo.huella(text) else None,
                          lambda quien: self.best_habit("alias", _fold(quien), 2), con_dia)

    def is_foreign(self, kind: str, id: int) -> bool:
        with self._lock:
            row = self._db.execute("SELECT ajeno FROM hazlo WHERE kind = ? AND item = ?", (kind, id)).fetchone()
        return row is None or row[0] == hazlo.AJENO

    def undrafted(self) -> list[tuple[str, int, str]]:
        """(tipo, id, texto) de lo abierto que es de la persona y a lo que nadie le ha intentado redactar un mensaje."""
        with self._lock:
            rows = self._db.execute(
                "SELECT h.kind, h.item, COALESCE(t.text, r.text), h.de FROM hazlo h "
                "LEFT JOIN tasks t ON h.kind = 'task' AND t.id = h.item AND t.done_at IS NULL AND t.list IS NULL "
                "LEFT JOIN reminders r ON h.kind = 'reminder' AND r.id = h.item AND r.done IN (0, 2) "
                "WHERE h.ajeno <> 1 AND COALESCE(t.text, r.text) IS NOT NULL ORDER BY h.rowid DESC").fetchall()
        return [(k, i, t) for k, i, t, de in rows if de != hazlo.huella(t)]

    def set_draft(self, kind: str, id: int, de: str, body: str) -> None:
        with self._lock:
            self._db.execute("UPDATE hazlo SET de = ?, borrador = ? WHERE kind = ? AND item = ?", (de, body, kind, id))
            self._commit()

    def _sin_fecha(self, id: int) -> None:
        if self._lote == threading.get_ident():
            self._nuevas.append(id)
        elif self.on_task is not None:
            try:
                self.on_task(id)
            except Exception:   # proponer una fecha nunca debe impedir que se apunte
                logging.exception("no pude sugerir una fecha")

    def suggest_task(self, id: int, day: str | None, time: str | None) -> bool:
        """La fecha que propone Aurora (None: se la quita). No cuenta como cambio de la persona: no toca updated_at, para que lo que
        ella haga sin conexión no choque con esto. Nunca pisa un día que ella eligió, ni un «sin fecha» a propósito."""
        with self._lock:
            n = self._db.execute("UPDATE tasks SET day = ?, time = ?, suggested = ?, rang = NULL WHERE id = ? AND done_at IS NULL "
                                 "AND (day IS NULL OR suggested = 1) AND COALESCE(suggested, 0) <> ? AND day IS NOT ?",
                                 (day, time if day else None, hazlo.SUGERIDA if day else None, id, hazlo.SIN_FECHA, day)).rowcount
            if n:
                with origen("programa"):
                    self._log("task", id, f"fecha sugerida: {self._cuando(day, time)}")
            self._commit()
        return n > 0

    def stale_suggestions(self, today: str) -> list[int]:
        with self._lock:
            return [i for (i,) in self._db.execute("SELECT id FROM tasks WHERE done_at IS NULL AND suggested = 1 AND day < ? ORDER BY id", (today,))]

    def undated_tasks(self) -> list[int]:
        """Pendientes sin fecha a los que se les puede proponer una, del más viejo al más nuevo."""
        with self._lock:
            return [i for (i,) in self._db.execute("SELECT id FROM tasks WHERE done_at IS NULL AND day IS NULL AND list IS NULL "
                                                   "AND COALESCE(suggested, 0) = 0 ORDER BY id")]

    def busy_days(self, now: datetime, menos: int = 0) -> dict[str, list[str | None]]:
        """Lo que ya hay por día desde hoy: {día: [horas o None]}. Sin las compras, lo que se repite ni el pendiente [menos]."""
        today, out = now.date().isoformat(), {}
        with self._lock:
            rows = self._db.execute("SELECT day, time FROM tasks WHERE done_at IS NULL AND list IS NULL AND day >= ? AND id <> ?",
                                    (today, menos)).fetchall()
            rows += self._db.execute("SELECT substr(due, 1, 10), substr(due, 12, 5) FROM reminders WHERE done = 0 AND repeat IS NULL "
                                     "AND due >= ?", (today,)).fetchall()
        for day, time in rows:
            out.setdefault(day, []).append(time)
        return out

    @staticmethod
    def _cuando(day: str | None, time: str | None) -> str:
        """Cómo se dice el día y la hora de un pendiente en el historial."""
        if not day:
            return "sin fecha"
        try:
            return momento(datetime.fromisoformat(f"{day}T{time}")) if time else fecha(datetime.fromisoformat(day).date())
        except ValueError:
            return day

    def schedule_task(self, id: int, day: str | None, time: str | None = None, dur: int | None = None) -> bool:
        """Cambia día, hora y duración. Sin día no hay hora (queda «sin fecha»). Hecho o no, se puede reprogramar."""
        with self._lock:
            n = self._db.execute("UPDATE tasks SET day = ?, time = ?, dur = COALESCE(?, dur), rang = NULL, updated_at = ?, suggested = ? WHERE id = ?",
                                 (day or None, (time or None) if day else None, dur, self._stamp(), None if day else hazlo.SIN_FECHA, id)).rowcount
            if n:
                self._log("task", id, f"movido a {self._cuando(day, time if day else None)}")
            self._commit()
        if n:
            self.ops.add("changed", "task", id, day=day or "", time=(time or "") if day else "")
        return n > 0

    def top_count(self, now: datetime) -> int:
        today = now.replace(hour=0, minute=0, second=0, microsecond=0).isoformat()
        with self._lock:
            return self._db.execute("SELECT COUNT(*) FROM tasks WHERE top = 1 AND (done_at IS NULL OR done_at >= ?)", (today,)).fetchone()[0]

    def set_task_top(self, id: int, on: bool, now: datetime) -> str | None:
        """«Mis 3 de hoy»: máximo tres. Devuelve el texto, None si no existe; Limit si ya hay tres."""
        with self._lock:
            row = self._db.execute("SELECT text, top FROM tasks WHERE id = ?", (id,)).fetchone()
            if row is None:
                return None
            if on and not row[1] and self.top_count(now) >= TOP:
                raise Limit(f"Ya tienes {TOP} prioridades. Quita una para elegir otra.")
            self._db.execute("UPDATE tasks SET top = ?, updated_at = ? WHERE id = ?", (int(bool(on)), self._stamp(), id))
            if row[1] != int(bool(on)):
                self._log("task", id, "puesto en «Mis 3 de hoy»" if on else "quitado de «Mis 3 de hoy»")
            self._commit()
        if on and not row[1]:
            self.ops.add("topped", "task", id)
        elif row[1] != int(bool(on)):
            self.ops.add("changed", "task", id)
        return row[0]

    def doing_count(self) -> int:
        with self._lock:
            return self._db.execute("SELECT COUNT(*) FROM tasks WHERE done_at IS NULL AND status = 'doing'").fetchone()[0]

    def tasks(self) -> list[tuple[int, str]]:
        with self._lock:
            return self._db.execute("SELECT id, text FROM tasks WHERE done_at IS NULL ORDER BY id").fetchall()

    def task_board(self, now: datetime, done_days: int = 7) -> dict[str, list[dict]]:
        """El tablero: por hacer, en curso y lo hecho en los últimos [done_days] días. Cada uno con todos sus datos (0.24):
        una app vieja solo lee id, text y day, así que los campos nuevos no le estorban."""
        since = (now - timedelta(days=done_days)).isoformat()
        with self._lock:
            open_ = self._db.execute(f"SELECT {TASK_COLS} FROM tasks WHERE done_at IS NULL ORDER BY id").fetchall()
            # 0.28: lo comprado que la persona ya limpió de la lista no vuelve a la pantalla
            done = self._db.execute(f"SELECT {TASK_COLS} FROM tasks WHERE done_at >= ? AND cleared_at IS NULL ORDER BY done_at DESC",
                                    (since,)).fetchall()
        out: dict[str, list[dict]] = {"todo": [], "doing": [], "done": []}
        for row in open_:
            item = self._task_dict(row)
            out[item["status"]].append(item)
        out["done"] = [self._task_dict(r) for r in done]
        return out

    # ---- 0.28: lista de compras

    def set_task_shop(self, id: int, qty: str | None = None, aisle: str | None = None, tienda: str | None = None) -> bool:
        """Cambia cantidad, pasillo o tienda de una compra. None = se queda como está; "" = se quita."""
        sets, args, said = [], [], []
        for col, value, name in (("qty", qty, "cantidad"), ("aisle", aisle, "pasillo"), ("tienda", tienda, "tienda")):
            if value is not None:
                sets.append(f"{col} = ?"); args.append(value or None); said.append(f"{name} «{value}»" if value else f"sin {name}")
        if not sets:
            return False
        with self._lock:
            n = self._db.execute(f"UPDATE tasks SET {', '.join(sets)}, updated_at = ? WHERE id = ?", (*args, self._stamp(), id)).rowcount
            if n:
                self._log("task", id, "compra: " + ", ".join(said))
            self._commit()
        if n:
            self.ops.add("changed", "task", id)
        return n > 0

    def open_shopping(self) -> list[dict]:
        with self._lock:
            rows = self._db.execute(f"SELECT {TASK_COLS} FROM tasks WHERE done_at IS NULL AND list = 'compras' ORDER BY id").fetchall()
        return [self._task_dict(r) for r in rows]

    def bought(self, since: datetime) -> list[dict]:
        """Lo comprado desde [since] (también lo ya limpiado de la lista), del más nuevo al más viejo."""
        with self._lock:
            rows = self._db.execute(f"SELECT {TASK_COLS} FROM tasks WHERE done_at >= ? AND list = 'compras' ORDER BY done_at DESC",
                                    (since.isoformat(),)).fetchall()
        return [self._task_dict(r) for r in rows]

    def clear_bought(self, now: datetime) -> int:
        """«Limpiar comprados»: lo ya comprado sale de la lista, pero no se borra (historial y «lo de siempre»)."""
        with self._lock:
            rows = self._db.execute("SELECT id, text FROM tasks WHERE done_at IS NOT NULL AND list = 'compras' AND cleared_at IS NULL").fetchall()
            ids = [i for i, _ in rows]
            for i, text in rows:
                self._db.execute("UPDATE tasks SET cleared_at = ?, updated_at = ? WHERE id = ?", (now.isoformat(), self._stamp(), i))
                self._log("task", i, f"limpiado de comprados «{text[:120]}»")
            self._commit()
        for i in ids:
            self.ops.add("deleted", "task", i)
        return len(ids)

    def set_habit(self, kind: str, key: str, value: str, now: datetime) -> None:
        """Como bump_habit, pero la última elección gana (se olvidan los otros valores de esa clave)."""
        with self._lock:
            self._db.execute("DELETE FROM habits WHERE kind = ? AND key = ? AND value <> ?", (kind, key, value))
        self.bump_habit(kind, key, value, now)

    def set_task_status(self, id: int, status: str, now: datetime) -> str | None:
        """Mueve un pendiente en el tablero: todo, doing o done (done lo palomea). Devuelve su texto o None.
        Lanza Limit si ya hay WIP en curso (la pantalla y la voz respetan la misma regla)."""
        if status == "done":
            return self.complete_task(id, now)
        with self._lock:
            row = self._db.execute("SELECT text, status, done_at FROM tasks WHERE id = ?", (id,)).fetchone()
            if row is None:
                return None
            was_doing = row[1] == "doing" and row[2] is None
            if status == "doing" and not was_doing and self.doing_count() >= WIP:
                raise Limit(f"Ya tienes {WIP} en curso. Termina uno antes de empezar otro.")
            # regresarlo desde «hecho» lo vuelve a abrir
            self._db.execute("UPDATE tasks SET status = ?, done_at = NULL, updated_at = ? WHERE id = ?",
                             ("doing" if status == "doing" else None, self._stamp(), id))
            self._log("task", id, ("reabierto, " if row[2] else "movido a ") + ("en curso" if status == "doing" else "por hacer"))
            self._commit()
        self.ops.add("reopened" if row[2] else "moved", "task", id, to="doing" if status == "doing" else "todo")
        return row[0]

    def set_task_day(self, id: int, day: str | None) -> bool:
        with self._lock:
            n = self._db.execute("UPDATE tasks SET day = ?, time = CASE WHEN ? IS NULL THEN NULL ELSE time END, updated_at = ?, "
                                 "suggested = ? WHERE id = ? AND done_at IS NULL",
                                 (day, day, self._stamp(), None if day else hazlo.SIN_FECHA, id)).rowcount
            if n:
                self._log("task", id, f"movido a {self._cuando(day, None)}")
            self._commit()
        if n:
            self.ops.add("changed", "task", id, day=day or "")
        return n > 0

    # ---- alarmas de pendientes con hora (también suenan, como los recordatorios)

    def timed_tasks(self) -> list[dict]:
        """Pendientes sin hacer con día y hora: los que deben sonar. Una hora sugerida no suena: él no la puso."""
        with self._lock:
            rows = self._db.execute("SELECT id, text, day, time, rang FROM tasks WHERE done_at IS NULL AND day IS NOT NULL "
                                    "AND time IS NOT NULL AND COALESCE(suggested, 0) <> 1 ORDER BY day, time").fetchall()
        out = []
        for i, t, d, tm, rang in rows:
            try:
                due = datetime.fromisoformat(f"{d}T{tm}")
            except ValueError:
                continue
            out.append({"id": i, "text": t, "due": due, "rang": rang})
        return out

    def mark_task_rang(self, id: int, due: datetime) -> None:
        with self._lock:
            self._db.execute("UPDATE tasks SET rang = ? WHERE id = ?", (due.isoformat(), id))
            self._commit()

    def complete_task_text(self, text: str, now: datetime) -> bool:
        """El botón «Hecho» de la alarma de un pendiente solo manda el texto: se palomea el de hoy con ese texto."""
        wanted, today = text.strip().casefold(), now.date().isoformat()
        with self._lock:
            for i, t in self._db.execute("SELECT id, text FROM tasks WHERE done_at IS NULL AND day = ? AND time IS NOT NULL ORDER BY time",
                                         (today,)).fetchall():
                if t.strip().casefold() == wanted:
                    return self.complete_task(i, now) is not None
        return False

    # ---- archivo oculto de notificaciones (contexto de largo plazo; nunca se lee entero)

    def archive_notification(self, n, now: datetime, days: int = 120, cap: int = 6000) -> None:
        with self._lock:
            self._db.execute("INSERT OR REPLACE INTO notif_archive (key, app, chat, text, ts) VALUES (?, ?, ?, ?, ?)",
                             (n.key, n.app, n.chat, n.text, n.ts.isoformat()))
            self._archived += 1
            if self._archived >= 50:   # recortar en cada aviso recorría y ordenaba todo el archivo: ahora cada 50, con índice
                self._archived = 0
                self._db.execute("DELETE FROM notif_archive WHERE ts < ?", ((now - timedelta(days=days)).isoformat(),))
                row = self._db.execute("SELECT ts FROM notif_archive ORDER BY ts DESC LIMIT 1 OFFSET ?", (cap - 1,)).fetchone()
                if row is not None:
                    self._db.execute("DELETE FROM notif_archive WHERE ts < ?", (row[0],))
            self._commit()

    def search_archive(self, find: str, since: datetime | None = None, limit: int = 40) -> list[tuple[str, str | None, str | None, datetime]]:
        """(app, chat, texto, fecha) de lo archivado que contenga [find] (en el chat o el texto), lo más nuevo primero."""
        wanted = _fold(find)
        with self._lock:
            rows = self._db.execute("SELECT app, chat, text, ts FROM notif_archive WHERE ts >= ? ORDER BY ts DESC",
                                    (since.isoformat() if since else "",)).fetchall()
        out = []
        for app, chat, text, ts in rows:
            if not wanted or wanted in _fold(f"{chat or ''} {text or ''} {app}"):
                out.append((app, chat, text, datetime.fromisoformat(ts)))
                if len(out) >= limit:
                    break
        return out

    def reescribe_archivo(self, cambia) -> int:
        """Pasa cada aviso archivado por [cambia](título, texto) → (título, texto) y guarda solo los que cambian (0.34: códigos viejos)."""
        with self._lock:
            rows = self._db.execute("SELECT key, chat, text FROM notif_archive").fetchall()
            nuevos = [(*n, k) for k, c, t in rows if (n := cambia(c, t)) != (c, t)]
            self._db.executemany("UPDATE notif_archive SET chat = ?, text = ? WHERE key = ?", nuevos)
            self._commit()
            return len(nuevos)

    def forget_archive_app(self, app: str) -> None:
        with self._lock:
            self._db.execute("DELETE FROM notif_archive WHERE app = ?", (app,))
            self._commit()

    # ---- contactos prioritarios

    def priority_contacts(self) -> list[str]:
        with self._lock:
            return [n for (n,) in self._db.execute("SELECT name FROM priority_contacts ORDER BY name")]

    def add_priority_contact(self, name: str, now: datetime) -> bool:
        name = " ".join(name.split())[:80]
        if not name or _fold(name) in {_fold(n) for n in self.priority_contacts()}:
            return False
        with self._lock:
            self._db.execute("INSERT OR REPLACE INTO priority_contacts (name, added_at) VALUES (?, ?)", (name, now.isoformat()))
            self._commit()
        return True

    def remove_priority_contact(self, name: str) -> int:
        wanted = _fold(name)
        with self._lock:
            gone = [n for n in self.priority_contacts() if wanted and _fold(n) == wanted]
            for n in gone:
                self._db.execute("DELETE FROM priority_contacts WHERE name = ?", (n,))
            self._commit()
        return len(gone)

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
            gone = []
            for i in ids:
                row = self._db.execute("SELECT text FROM tasks WHERE id = ?", (i,)).fetchone()
                if row and self._db.execute("DELETE FROM tasks WHERE id = ?", (i,)).rowcount:
                    gone.append(i)
                    self._log("task", i, f"borrado «{row[0][:120]}»")
            self._commit()
        for i in gone:
            self.ops.add("deleted", "task", i)
        return len(gone)

    def find_notes(self, find: str) -> list[tuple[int, str]]:
        """(id, texto) de las notas que contienen [find], sin importar acentos ni mayúsculas."""
        wanted = _fold(find)
        with self._lock:
            rows = self._db.execute("SELECT id, text FROM notes ORDER BY id").fetchall()
        return [(i, t) for i, t in rows if wanted and wanted in _fold(t)]

    def delete_notes(self, ids: list[int]) -> int:
        with self._lock:
            gone = []
            for i in ids:
                row = self._db.execute("SELECT text FROM notes WHERE id = ?", (i,)).fetchone()
                if row and self._db.execute("DELETE FROM notes WHERE id = ?", (i,)).rowcount:
                    gone.append(i)
                    self._log("note", i, f"borrada «{row[0][:120]}»")
            self._commit()
        for i in gone:
            self.ops.add("deleted", "note", i)
        return len(gone)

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
            self._commit()

    def complete_task(self, id: int, now: datetime) -> str | None:
        """Palomea un pendiente y devuelve su texto, o None si no existe o ya estaba hecho."""
        with self._lock:
            row = self._db.execute("SELECT text FROM tasks WHERE id = ? AND done_at IS NULL", (id,)).fetchone()
            if row is None:
                return None
            self._db.execute("UPDATE tasks SET done_at = ?, updated_at = ? WHERE id = ?", (now.isoformat(), self._stamp(), id))
            self._log("task", id, f"marcado hecho «{row[0][:120]}»")
            self._commit()
        self.ops.add("done", "task", id)
        return row[0]

    # ---- 0.27: historial de cada cosa

    def _log(self, kind: str, id: int, what: str) -> None:
        """Anota un cambio de una cosa con su origen. Va dentro del mismo guardado que el cambio."""
        with self._lock:
            now = self._now()
            self._db.execute("INSERT INTO changes (at, kind, item, what, origin) VALUES (?, ?, ?, ?, ?)",
                             (now.isoformat(timespec="seconds"), kind, id, what[:300], ORIGEN.get()))
            self._logged += 1
            if self._logged >= 100:   # recortar de vez en cuando, no en cada cambio
                self._logged = 0
                self._db.execute("DELETE FROM changes WHERE at < ?", ((now - timedelta(days=HISTORY_DAYS)).isoformat(),))
                self._db.execute("DELETE FROM changes WHERE id NOT IN (SELECT id FROM changes ORDER BY id DESC LIMIT ?)", (HISTORY_CAP,))

    def history(self, kind: str, id: int) -> list[dict]:
        """Lo que le pasó a una cosa, del más viejo al más nuevo: [{"at", "what", "origin"}]."""
        with self._lock:
            rows = self._db.execute("SELECT at, what, origin FROM changes WHERE kind = ? AND item = ? ORDER BY id", (kind, id)).fetchall()
        return [{"at": at, "what": w, "origin": o} for at, w, o in rows]

    def history_find(self, text: str, limit: int = 30) -> list[dict]:
        """Cambios cuyo texto menciona [text] (también de cosas ya borradas), lo más nuevo primero."""
        wanted = _fold(text)
        with self._lock:
            rows = self._db.execute("SELECT at, kind, item, what, origin FROM changes ORDER BY id DESC").fetchall()
        out = []
        for at, kind, item, what, o in rows:
            if wanted and wanted in _fold(what):
                out.append({"at": at, "kind": kind, "id": item, "what": what, "origin": o})
                if len(out) >= limit:
                    break
        return out

    # ---- 0.27: una sola lista (pares repetidos)

    def open_items(self) -> list[dict]:
        """Pendientes sin hacer y recordatorios pendientes o vencidos: {"kind", "id", "text", "when"}. Una fecha sugerida no es de él: sin fecha."""
        with self._lock:
            tasks = self._db.execute("SELECT id, text, CASE WHEN suggested = 1 THEN NULL ELSE day END, time FROM tasks "
                                     "WHERE done_at IS NULL ORDER BY id").fetchall()
        out = [{"kind": "task", "id": i, "text": t, "when": (f"{d}T{tm}" if tm else d) if d else None} for i, t, d, tm in tasks]
        out += [{"kind": "reminder", "id": r.id, "text": r.text, "when": r.due.isoformat(timespec="minutes")}
                for r in self._reminders("done IN (0, 2)")]
        return out

    def distinct_keys(self) -> set[str]:
        with self._lock:
            return {k for (k,) in self._db.execute("SELECT key FROM dup_distinct")}

    def mark_distinct(self, key: str) -> None:
        with self._lock:
            self._db.execute("INSERT OR REPLACE INTO dup_distinct (key, at) VALUES (?, ?)", (key[:80], self._stamp()))
            self._commit()

    def reminder_any(self, id: int) -> Reminder | None:
        """Un recordatorio aunque ya esté hecho (para poder borrarlo por voz)."""
        found = self._reminders("id = ?", (id,))
        return found[0] if found else None

    # ---- 0.27: notas en el orden que la persona elija

    def move_note(self, id: int, before: int | None) -> bool:
        """Pone la nota justo antes de [before] (None: al final). Las fijadas siguen arriba."""
        with self._lock:
            order = [i for (i,) in self._db.execute(f"SELECT id FROM notes ORDER BY {NOTE_ORDER}")]
            if id not in order or (before is not None and (before not in order or before == id)):
                return False
            order.remove(id)
            order.insert(order.index(before) if before is not None else len(order), id)
            # se numeran de nuevo de mayor a menor: la primera lleva el número más alto
            self._db.executemany("UPDATE notes SET pos = ? WHERE id = ?", [(float(len(order) - n), i) for n, i in enumerate(order)])
            self._db.execute("UPDATE notes SET updated_at = ? WHERE id = ?", (self._stamp(), id))
            text = self._db.execute("SELECT text FROM notes WHERE id = ?", (id,)).fetchone()[0]
            self._log("note", id, f"cambiada de lugar «{text[:80]}»")
            self._commit()
        self.ops.add("changed", "note", id)
        return True
