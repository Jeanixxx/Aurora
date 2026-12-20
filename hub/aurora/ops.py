"""Lo que cambió en este turno, para que la app lo anime. Lo llena el código (Store), nunca el modelo.

Cada cambio es {"op", "kind", "id"} con valores cerrados; la app vuelve a leer los datos del hub y anima por tipo e id.
"""
import threading

KINDS = frozenset({"reminder", "task", "note"})
OPS = frozenset({"added", "changed", "done", "reopened", "moved", "deleted", "topped"})
COLUMNS = frozenset({"todo", "doing", "done"})
MAX = 20   # un turno con más cambios que esto solo refresca: la app anima a lo mucho los 3 primeros


class Ops:
    def __init__(self):
        self._items: list[dict] = []
        self._lock = threading.Lock()
        self._owner: int | None = None   # hilo del turno de voz o chat que se está contestando (None = todos cuentan)

    def add(self, op: str, kind: str, id: int, **extra) -> None:
        if op not in OPS or kind not in KINDS or not isinstance(id, int) or isinstance(id, bool) or id < 0:
            raise ValueError(f"cambio inválido: {op} {kind} {id}")
        item = {"op": op, "kind": kind, "id": id}
        if "to" in extra and extra["to"] in COLUMNS:
            item["to"] = extra["to"]
        for key in ("day", "time"):
            v = extra.get(key)
            if isinstance(v, str) and (len(v) == 10 if key == "day" else len(v) == 5):
                item[key] = v
        with self._lock:
            # un toque en la pantalla mientras Aurora contesta no es parte de lo que ella hizo: no se anima como suyo
            if self._owner is not None and threading.get_ident() != self._owner:
                return
            if len(self._items) < MAX:
                self._items.append(item)

    def clear(self) -> None:
        with self._lock:
            self._items.clear()

    def capture(self) -> None:
        """Desde ahora solo cuenta lo que cambie este hilo (el que contesta el turno). Empieza vacío."""
        with self._lock:
            self._items.clear()
            self._owner = threading.get_ident()

    def items(self) -> list[dict]:
        with self._lock:
            return [dict(i) for i in self._items]
