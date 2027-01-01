import logging
import re
import threading
import time
import uuid
from collections import deque


NO_CERRO = "No pude volver a bloquear"   # 0.34: la nota del desbloqueo con audífonos: lo pedido sí se hizo


def partial(detail: str) -> str | None:
    """El teléfono responde «ok, <nota>» cuando algo se hizo a medias (solo se abrió el marcador, la app no aceptó la
    búsqueda…). Devuelve la nota lista para decirse, o None si se hizo completo."""
    head = (detail or "").split("|", 1)[0].strip()
    if not head.lower().startswith("ok,"):
        return None
    note = head[3:].strip().rstrip(".")
    if not note:
        return None
    # 0.34: si el contacto no era exactamente el que dijo, se aclara a quién
    quien = re.search(r"\|parcial=1.*\|nombre=(.+)$", detail)
    return note[:1].upper() + note[1:] + "." + (f" Es para {quien.group(1).strip()}." if quien else "")


def sin_certeza(cmd: dict, ok: bool, detail: str) -> bool:
    """0.35: la app recibió la orden pero no alcanzó a decir si la hizo («tardó demasiado y no sé si quedó anotado»). No es un «no»: darla
    por fallida invita a repetirla, y un gasto repetido queda doble."""
    return not ok and cmd.get("type") in ("app_run", "abaco_add", "abaco_undo") and "no sé si quedó" in (detail or "").lower()


def sonando(detail: str) -> str:
    """0.34: lo que de verdad suena, según el teléfono («ok|sonando=Título — Artista»), o "" si no lo dijo."""
    m = re.search(r"\|sonando=(.+)$", detail or "")
    return m.group(1).strip()[:200] if m else ""


class Outbox:
    """Cola de órdenes para el teléfono, con acuse de recibo: el hub no afirma que algo se hizo
    hasta que el teléfono lo reporta."""

    DURABLE = ("speak",)
    KEEP = 3600.0  # tras una hora ya nadie espera el acuse de una orden: se olvida para no crecer sin fin

    def __init__(self, clock=time.monotonic, reply_ttl: float = 30.0):
        self._clock = clock
        self._reply_ttl = reply_ttl
        self._q: deque = deque()
        self._events: dict[str, threading.Event] = {}
        self._results: dict[str, tuple[bool, str]] = {}
        self._born: dict[str, float] = {}
        self._delivery: dict[str, object] = {}   # qué hacer cuando el teléfono recoja la orden
        self._lock = threading.Condition()   # candado y, a la vez, aviso de «hay una orden»
        # 0.25: órdenes ya mandadas que el teléfono aún no confirma haber recibido (solo con la app que manda «ack»)
        self._inflight: dict[str, tuple[dict, float]] = {}
        self.last_id: str | None = None
        self.last_reply_id: str | None = None
        self._prisa = 0.0     # 0.34: cuándo pidió algo más el usuario mientras se esperaba un acuse (ver [espera])
        self.oyentes: list = []   # 0.34: se llaman con (id, orden, None) al salir y (id, orden, (ok, detalle)) al volver (dinero.py)
        self._cmds: dict[str, dict] = {}
        self.on_push = None   # 0.31: se llama con el id de cada orden nueva (el timbre de ntfy, ver timbre.py)

    def push(self, cmd: dict, on_delivered=None) -> str:
        cid = uuid.uuid4().hex
        self._cmds[cid] = cmd
        self._cuenta(cid, None)   # antes de entrar a la fila: el teléfono puede contestar en el instante en que la vea
        with self._lock:
            now = self._clock()
            for old in [c for c, t in self._born.items() if now - t > self.KEEP]:
                self._born.pop(old); self._events.pop(old, None); self._results.pop(old, None); self._inflight.pop(old, None); self._cmds.pop(old, None)
            self._born[cid] = now
            self._events[cid] = threading.Event()
            self._q.append(({**cmd, "id": cid}, self._clock()))
            self.last_id = cid
            if on_delivered is not None:
                self._delivery[cid] = on_delivered
            if cmd.get("type") == "reply":
                self.last_reply_id = cid
            self._lock.notify_all()
        if self.on_push is not None:   # fuera del candado: el timbre vuelve a preguntar por la fila
            try:
                self.on_push(cid)
            except Exception:
                logging.exception("no pude avisar de la orden nueva")
        return cid

    def _cuenta(self, cid: str, res: tuple[bool, str] | None) -> None:
        cmd = self._cmds.get(cid)
        for oye in self.oyentes if cmd is not None else ():
            try:
                oye(cid, cmd, res)
            except Exception:
                logging.exception("falló quien oye la cola de órdenes")

    def pendiente(self, cid: str) -> bool:
        """0.31: ¿la orden sigue en la fila, sin que el teléfono la haya recogido?"""
        with self._lock:
            return any(c["id"] == cid for c, _ in self._q)

    def pop_all(self, wait: float = 0, ack: list[str] | None = None) -> list[dict]:
        """Con [wait], si no hay nada se queda esperando: la orden sale en cuanto existe, sin que el teléfono pregunte a cada rato.

        [ack] (app 0.24.3+): los ids que el teléfono SÍ recibió en la vuelta anterior. Lo que salió y no aparece ahí se
        perdió en el camino (la red se cayó con la espera abierta) y se vuelve a mandar; el teléfono ignora los repetidos.
        Sin [ack] (app anterior) todo funciona como antes: lo que sale se da por entregado."""
        confirmed: list = []
        with self._lock:
            if ack is not None:
                for cid in ack:
                    if cid in self._inflight:
                        self._inflight.pop(cid)
                        if cid in self._delivery:
                            confirmed.append(self._delivery.pop(cid))
                if self._inflight:   # salieron y nadie dijo haberlas recibido: vuelven al frente de la fila
                    lost = sorted(self._inflight.values(), key=lambda ct: ct[1])
                    self._inflight.clear()
                    self._q.extendleft(reversed(lost))
        self._run(confirmed)
        with self._lock:
            if wait > 0:
                # solo espera el más nuevo: uno anterior suele ser una conexión que el teléfono ya abandonó y se llevaría la orden
                self._waiter = me = getattr(self, "_waiter", 0) + 1
                self._lock.notify_all()
                self._lock.wait_for(lambda: bool(self._q) or me != self._waiter, timeout=wait)
                if me != self._waiter:
                    return []
            now = self._clock()
            # una orden que el usuario ya dio por no confirmada (llamar, enviar, poner música…) nunca debe salir tarde
            # los recordatorios («speak») sí esperan a que el teléfono vuelva
            kept = [(c, t) for c, t in self._q if c["type"] in self.DURABLE or now - t <= self._reply_ttl]
            out = [c for c, _ in kept]
            self._q.clear()
            if ack is not None:   # se confirman en la siguiente vuelta, cuando el teléfono diga que las recibió
                self._inflight.update({c["id"]: (c, t) for c, t in kept})
                delivered = []
            else:
                delivered = [self._delivery.pop(c["id"]) for c in out if c["id"] in self._delivery]
        self._run(delivered)
        return out

    @staticmethod
    def _run(callbacks: list) -> None:
        for done in callbacks:
            try:
                done()
            except Exception:   # la cola ya se vació: si esto escapa, se pierden todas las órdenes
                logging.exception("no pude marcar una orden como entregada")

    def report(self, cid: str, ok: bool, detail: str) -> bool:
        with self._lock:
            ev = self._events.get(cid)
            if ev is None:
                return False
            self._results[cid] = (ok, detail)
        self._cuenta(cid, (ok, detail))   # antes de soltar a quien espera: lo que conteste ya no debe usar datos viejos
        ev.set()
        return True

    def prisa(self) -> None:
        """0.34: el usuario ya está pidiendo otra cosa: una espera larga no debe hacerlo esperar a él."""
        self._prisa = time.monotonic()

    def espera(self, cid: str, largo: float, corto: float = 8.0, al_tardar=None, tarda: float = 5.0,
               recoge: float = 0.0) -> tuple[bool, str] | None:
        """0.34: como [wait], para lo que puede tardar (la música hasta que suena, desbloquear, una app dormida). Pasados [corto] segundos
        solo sigue esperando, hasta [largo], si el teléfono ya recogió la orden (o no han pasado [recoge]) y el usuario no pide otra cosa.
        [al_tardar]: se llama una vez si a los [tarda] segundos no hay acuse (para decir «un momento»)."""
        ev = self._events.get(cid)
        if ev is not None:
            inicio = time.monotonic()
            while not ev.is_set():
                va = time.monotonic() - inicio
                if va >= max(largo, corto) or (va >= corto and (self._prisa > inicio or (va >= recoge and self.pendiente(cid)))):
                    break
                if al_tardar is not None and va >= tarda:
                    al_tardar, avisa = None, al_tardar
                    try:
                        avisa()
                    except Exception:
                        logging.exception("no pude decir que tarda")
                ev.wait(max(0.01, min(0.25, (corto if va < corto else largo) - va)))
        return self.wait(cid, 0)

    def wait(self, cid: str, timeout: float) -> tuple[bool, str] | None:
        ev = self._events.get(cid)
        if ev is None:
            return None
        if not ev.wait(timeout):
            with self._lock:  # nadie espera ya el acuse: si el teléfono aún no la recogió, se retira
                self._q = deque((c, t) for c, t in self._q if c["id"] != cid)
                self._inflight.pop(cid, None)   # tampoco se reenvía: al usuario ya se le dijo que no se confirmó
            return None
        res = self._results.get(cid)
        return None if res is not None and sin_certeza(self._cmds.get(cid, {}), *res) else res   # se dice igual que una orden sin acuse
