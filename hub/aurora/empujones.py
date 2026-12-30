"""0.34 «lo empuja»: a lo mucho tres veces al día (6:30, 17:30 y 21:00; en día libre la de la mañana es a las 9:00) Aurora dice UNA
cosa concreta por hacer, con su paso ya listo. La de la noche mira a mañana.

Todo lo decide el código, sin Claude. Se calla si no hay nada útil, si va manejando, si está en una cita, si hay una pregunta
esperando su sí o si está por sonar un recordatorio. No repite el mismo pendiente dos veces seguidas; a la tercera sin que lo
toque pregunta si se borra (borrar siempre lleva su sí) y después solo lo menciona una vez por semana.
"""
import json
import logging
import time
from datetime import date, datetime, timedelta
from typing import Callable

from .hazlo import COMPRA, LLAMADA, MENSAJE, RUTA, descansa, entender, es_infinitivo, horario
from .tools import Tool

TURNOS = {"manana": "06:30", "tarde": "17:30", "noche": "21:00"}
DICHOS = {"manana": "en la mañana", "tarde": "en la tarde", "noche": "en la noche"}
MANANA_LIBRE = "09:00"
VENTANA = timedelta(minutes=30)      # si no se pudo en ese rato, ese turno se pierde: tarde ya no sirve
CERCA = timedelta(minutes=90)        # el resumen de la mañana a esta distancia del turno lo lleva dentro
IGNORADO = 3                         # veces sin que lo toque: se pregunta si se borra
CADA_IGNORADO = timedelta(days=7)


class Coche:
    """¿Va manejando? Lo dice la app en /commands («coche»); una app que no lo dice solo deja saber cuándo pidió el resumen al
    subir al coche: se supone que maneja un rato."""
    TRAYECTO, FRESCO = 45 * 60.0, 180.0

    def __init__(self, clock: Callable[[], float] = time.monotonic):
        self._clock, self._subio, self._dijo = clock, None, None

    def subio(self) -> None:
        self._subio = self._clock()

    def dice(self, on: bool | None) -> None:
        if on is not None:
            self._dijo = (bool(on), self._clock())
            if not on:
                self._subio = None

    def maneja(self) -> bool:
        if self._dijo is not None and self._clock() - self._dijo[1] < self.FRESCO:
            return self._dijo[0]
        return self._subio is not None and self._clock() - self._subio < self.TRAYECTO


class Empujones:
    def __init__(self, store, sched, decir: Callable[[str, str, str], None], en_cita: Callable[[datetime], bool | None] = lambda now: False,
                 maneja: Callable[[], bool] = lambda: False, espera_si: Callable[[], bool] = lambda: False,
                 now: Callable[[], datetime] = datetime.now):
        """[decir](texto, nota, recuerdo): lo manda al teléfono y lo deja en la conversación para que «ya lo hice» se entienda.
        [en_cita]: True, False o None si el teléfono no contestó."""
        self._store, self._sched, self._decir, self._now = store, sched, decir, now
        self._en_cita, self._maneja, self._espera_si = en_cita, maneja, espera_si
        self._pregunto: datetime | None = None   # última vez que se le preguntó al teléfono por la agenda

    # ---- ajustes

    def _json(self, key: str) -> dict:
        try:
            v = json.loads(self._store.setting(key) or "{}")
            return v if isinstance(v, dict) else {}
        except ValueError:
            return {}

    def activos(self, dia: date) -> list[str]:
        cfg = self._json("empujones")
        hoy = cfg.get("hoy") or {}
        quedan = hoy.get("turnos", []) if hoy.get("dia") == dia.isoformat() else cfg.get("turnos", TURNOS)
        return [t for t in TURNOS if t in quedan]

    def ajusta(self, turnos: list[str] | None = None, solo_hoy: bool = False) -> str:
        chosen = [t for t in TURNOS if t in (turnos or [])]
        cfg = {**self._json("empujones"), "hoy": {"dia": self._now().date().isoformat(), "turnos": chosen}} if solo_hoy else {"turnos": chosen}
        self._store.set_setting("empujones", json.dumps(cfg))
        if not chosen:
            return "Listo: hoy ya no te empujo; mañana sigo." if solo_hoy else "Listo: ya no te empujo. Cuando quieras que vuelva, me dices."
        cuales = " y ".join(filter(None, [", ".join(DICHOS[t] for t in chosen[:-1]), DICHOS[chosen[-1]]]))
        return f"Listo: {'hoy ' if solo_hoy else ''}te empujo {cuales}."

    # ---- cuándo

    def _hora(self, turno: str, dia: date) -> datetime:
        at = {**TURNOS, **self._json("empujones_horas")}[turno]
        if turno == "manana" and descansa(dia, horario(self._store)):
            at = max(at, MANANA_LIBRE)
        return datetime.combine(dia, datetime.strptime(at, "%H:%M").time())

    def _toca(self, now: datetime) -> str | None:
        hechos = self._json("empujones_hechos").get(now.date().isoformat(), [])
        return next((t for t in self.activos(now.date()) if t not in hechos and self._hora(t, now.date()) <= now <= self._hora(t, now.date()) + VENTANA), None)

    def _hecho(self, turno: str, now: datetime) -> None:
        dia = now.date().isoformat()
        self._store.set_setting("empujones_hechos", json.dumps({dia: [*self._json("empujones_hechos").get(dia, []), turno]}))

    def _en_resumen(self, now: datetime) -> bool:
        """El resumen de la mañana suena más o menos a esta hora: el empujón va dentro de él, no aparte."""
        at = self._store.setting("brief_at")
        if not at:
            return False
        brief = datetime.combine(now.date(), datetime.strptime(at, "%H:%M").time())
        return abs(brief - self._hora("manana", now.date())) <= CERCA

    def _ocupado(self, now: datetime) -> bool:
        if self._maneja() or self._espera_si():
            return True
        pronto = [i for i in self._sched.upcoming(now - timedelta(minutes=5), days=1, tasks=True)
                  if datetime.fromisoformat(i["due"]) <= now + timedelta(minutes=5)]
        if pronto or any(r.due > now - timedelta(minutes=5) for r in self._sched.overdue()):   # dos avisos encimados no se entienden
            return True
        if self._pregunto is not None and now - self._pregunto < timedelta(minutes=5):
            return True
        self._pregunto = now
        # None: el teléfono no contestó. Mandarlo igual lo haría sonar horas después, cuando vuelva
        if self._en_cita(now) is not False:
            return True
        self._pregunto = None
        return False

    # ---- qué

    def _elige(self, turno: str, now: datetime) -> dict | None:
        """El pendiente más útil para este turno, o None. Nunca el mismo del empujón anterior."""
        dia = (now.date() + timedelta(days=turno == "noche")).isoformat()
        memoria, ultimo = self._json("empujados"), self._store.setting("empujon_ultimo")
        board = self._store.task_board(now)

        def sirve(t: dict) -> bool:
            if t["list"] or not t["day"] or str(t["id"]) == ultimo or (t["day"] != dia and (turno == "noche" or t["day"] > dia)):
                return False
            if t["time"] and not t["suggested"] and turno != "noche" and t["day"] == dia:
                # ya tiene su propia alarma: a esa hora suena sola
                if abs(datetime.fromisoformat(f"{t['day']}T{t['time']}") - now) < timedelta(hours=1):
                    return False
            m = self._visto(memoria, t)
            return m["n"] <= IGNORADO or now - datetime.fromisoformat(m["at"]) >= CADA_IGNORADO

        found = [t for t in board["todo"] + board["doing"] if sirve(t)]
        return min(found, key=lambda t: (not t["top"], t["suggested"], t["day"] != dia, t["step"] is None, t["time"] or "99", t["id"]),
                   default=None)

    @staticmethod
    def _visto(memoria: dict, t: dict) -> dict:
        """Cuántas veces se le empujó desde la última vez que él lo tocó."""
        m = memoria.get(str(t["id"]))
        return m if isinstance(m, dict) and m.get("u") == t["updated_at"] else {"n": 0, "at": "2000-01-01T00:00:00", "u": t["updated_at"]}

    def _arma(self, turno: str, now: datetime) -> tuple[str, dict] | None:
        t = self._elige(turno, now)
        if t is None:
            return None
        if self._visto(self._json("empujados"), t)["n"] == IGNORADO:
            # sin preguntar «¿lo borro?»: al pedirlo ya viene la única pregunta, la de delete_task
            return f"«{_corto(t['text'])}» lleva varios días sin moverse. Si ya no va, dime que lo borre; si sigue, dime para qué día.", t
        return frase(t, turno), t

    def _apunta(self, t: dict, now: datetime) -> None:
        memoria = self._json("empujados")
        memoria[str(t["id"])] = {"n": self._visto(memoria, t)["n"] + 1, "at": now.isoformat(timespec="seconds"), "u": t["updated_at"]}
        self._store.set_setting("empujados", json.dumps(dict(sorted(memoria.items(), key=lambda kv: kv[1]["at"])[-60:])))
        self._store.set_setting("empujon_ultimo", str(t["id"]))

    # ---- las dos salidas

    def tick(self) -> bool:
        now = self._now()
        turno = self._toca(now)
        if turno is None or (turno == "manana" and self._en_resumen(now)):
            return False
        if self._arma(turno, now) is None or self._ocupado(now):   # sin nada útil no se molesta ni al teléfono
            return False
        now = self._now()
        armado = self._arma(turno, now)   # se vuelve a mirar: preguntar por la agenda tarda, y pudo tacharlo mientras
        if armado is None:
            return False
        said, t = armado
        # en la conversación queda su número, para que «ya lo hice» o «bórralo» se entiendan; el texto de Duet es de terceros y no entra
        dicho = self._decir(said, f"(Aviso automático: un empujón sobre el pendiente #{t['id']}. Si dice que ya lo hizo, complete_task; si pide borrarlo, delete_task.)",
                            f"Le recordé el pendiente #{t['id']}." if self._store.is_foreign("task", t["id"]) else said)
        if dicho is False:   # había una pregunta esperando, u otro aviso: en un rato, si el turno sigue abierto
            self._pregunto = now
            return False
        self._hecho(turno, now)
        self._apunta(t, now)
        return True

    def con_resumen(self, brief: Callable[[], str]) -> str:
        """El resumen de la mañana con el empujón al final, si caen a la misma hora."""
        said, now = brief(), self._now()
        try:
            if "manana" in self.activos(now.date()) and self._en_resumen(now) \
                    and "manana" not in self._json("empujones_hechos").get(now.date().isoformat(), []):
                self._hecho("manana", now)
                armado = self._arma("manana", now)
                if armado is not None:
                    self._apunta(armado[1], now)
                    return f"{said} {armado[0]}"
        except Exception:   # el resumen sale de todos modos
            logging.exception("no pude armar el empujón de la mañana")
        return said

    def tools(self) -> list[Tool]:
        return [Tool("empujones", "Cambia los empujones (avisos automáticos de qué le falta hacer). turnos: los que quedan encendidos; vacío = ninguno. "
                     "solo_hoy=true: el cambio vale nada más por hoy.",
                     {"type": "object", "properties": {"turnos": {"type": "array", "items": {"type": "string", "enum": list(TURNOS)}},
                                                       "solo_hoy": {"type": "boolean"}}, "required": ["turnos"]}, self.ajusta)]


def _corto(text: str, size: int = 90) -> str:
    text = " ".join(text.split()).rstrip(".")
    return text if len(text) <= size else text[:size].rsplit(" ", 1)[0] + "…"


def frase(t: dict, turno: str) -> str:
    """«Te falta escribirle a Rosa; ya te dejé el mensaje listo.» El paso solo se menciona si de verdad está."""
    empieza = {"manana": "Hoy te toca", "tarde": "Te falta", "noche": "Mañana te toca"}[turno]
    i, step = entender(t["text"]), t["step"] or {}
    listo = {"message": "ya te dejé el mensaje listo", "call": "ya te dejé el botón para marcar", "navigate": "ya te dejé la ruta",
             "shop": "con un toque lo paso a tus compras", "appointment": "ya te dejé el calendario para elegir el día"}.get(step.get("kind", ""), "")
    if i.tipo == MENSAJE and i.al:
        que = f"escribirle {i.al}"
    elif i.tipo == LLAMADA and i.al:
        que = f"llamarle {i.al}"
    elif i.tipo == RUTA and i.al:
        que = f"ir {i.al}"
    elif i.tipo == COMPRA and i.resto:
        que = f"comprar {_corto(i.resto)}"
    else:
        text = _corto(t["text"])
        que = text[:1].lower() + text[1:] if es_infinitivo(text) else f"esto: «{text}»"
    return f"{empieza} {que}" + (f"; {listo}." if listo else ".")
