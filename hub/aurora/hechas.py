"""0.34: lo que Aurora hizo en las apps de Jean, para que «deshaz eso» deshaga justo eso, y hacia atrás si lo pide otra vez.

La app guarda sus últimas órdenes con el id que les puso el hub (contrato v2, docs/apps-conectadas.md); aquí solo se recuerda cuál fue
cada una. Con [store] sobrevive a un reinicio del hub. Una orden sin acuse también se anota: pudo hacerse, y pedir que se deshaga algo
que no pasó no hace daño (la app contesta que no la tiene).
"""
import json
import threading
from dataclasses import asdict, dataclass
from datetime import datetime
from typing import Callable

TOPE = 20              # las que el contrato pide que la app recuerde
AJUSTE = "ordenes_en_apps"


@dataclass(frozen=True)
class Hecha:
    app: str
    id: str
    dijo: str          # lo que contestó la app: «Agregué Música, $129 al mes.»
    at: str
    via: str = "v2"    # «v2» (app_run), «puente» (abaco_add, el de siempre) o «idea» (la Bandeja de Eureka)
    segura: bool = True   # False: el teléfono no confirmó


class Hechas:
    def __init__(self, store=None, now: Callable[[], datetime] = datetime.now):
        self._store, self._now, self._lock = store, now, threading.Lock()
        self._l: list[Hecha] = []
        try:
            self._l = [Hecha(**h) for h in json.loads(store.setting(AJUSTE) or "[]")][-TOPE:] if store is not None else []
        except (ValueError, TypeError):
            pass
        getattr(store, "al_olvidar", []).append(self.olvida)

    def olvida(self) -> None:
        """«Olvida todo»: lo que contestaron las apps también se borra (ya no se podrá deshacer hablando)."""
        with self._lock:
            self._l = []
            self._guarda()

    def _guarda(self) -> None:
        if self._store is not None:
            self._store.set_setting(AJUSTE, json.dumps([asdict(h) for h in self._l], ensure_ascii=False))

    def anota(self, app: str, id: str, dijo: str, via: str = "v2", segura: bool = True) -> None:
        with self._lock:
            self._l = [h for h in self._l if h.id != id] + [Hecha(app, id, " ".join(dijo.split())[:200], self._now().isoformat(), via, segura)]
            del self._l[:-TOPE]
            self._guarda()

    def quita(self, id: str) -> None:
        with self._lock:
            self._l = [h for h in self._l if h.id != id]
            self._guarda()

    def todas(self, app: str = "") -> list[Hecha]:
        """De la más nueva a la más vieja."""
        with self._lock:
            return [h for h in reversed(self._l) if not app or h.app == app]

    def minutos(self, h: Hecha) -> float:
        try:
            return (self._now() - datetime.fromisoformat(h.at)).total_seconds() / 60
        except ValueError:
            return 1e9
