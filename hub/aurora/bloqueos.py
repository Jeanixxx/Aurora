"""0.34: lo que él pidió y Aurora no pudo hacer. Queda en una nota por semana («Aurora no pudo · semana del 14 de diciembre»),
con la fecha, lo pedido y el motivo; el domingo en la tarde se le manda a Duet por el túnel, una sola vez por semana.

Lo decide el código: mira lo que contestó cada herramienta en el turno y lo que contestó el teléfono tras un «sí». El modelo solo
ayuda con no_pude, para cuando no tiene con qué hacerlo. Lo que no es un fallo no se anota: él dijo que no, falta un dato, no
hubo resultados, o falló y luego sí salió en el mismo turno.
"""
import json
import logging
import re
import threading
from dataclasses import replace
from datetime import date, datetime, timedelta
from typing import Callable

from .app_links import APPS
from .codes import has_code
from .guard import es_de_fuera
from .learning import is_sensitive
from .tools import Tool, obj
from .when import fecha

MAX_RENGLONES = 40    # por semana
MAX_TURNO = 3
SEMANAS = 6           # las que se recuerdan (las notas se quedan)
ENVIO = (6, 17)       # domingo a las 17:00
ESPERA = timedelta(minutes=30)
OCULTO = "(algo con datos sensibles)"

_FALLA = re.compile(r"^no pude\b|^se lo pedí al teléfono, pero no confirmó|no está instalad|no respondió|^no conozco la app|no tiene «|"
                    r"no existe esa función|esa función no existe|no puedo leer archivos|no puedo leer|se enciende desde la app|"
                    r"no sabe hacer|todavía no (?:acepta|sabe)|falta shizuku|hay que activar|ya no reconoce|aún no tiene una copia|"
                    r"\bno pudo:|\bno lo hizo:|^solo puedo |^no sé cambiar|^no lo anoté en ábaco|^no lo quité de ábaco|falta el permiso", re.IGNORECASE)
# contestaciones normales: falta un dato, no hay resultados o hay que elegir
_NORMAL = re.compile(r"¿|no encontr|no hay\b|sin resultados|hay varios|varias?:|varios:|pediste otra cosa|\bfalta (?!el permiso|shizuku|activar|encender)|pregúnta|\bNO (?:hecho|guardad|anotad|borrad|movid|quitad)", re.IGNORECASE)
_SALIO = re.compile(r"^(?:Recordatorio #|Cita agendada|Lo puse|Listo|Hecho|Anoté|Guardé)", re.IGNORECASE)   # se hizo, aunque algo de lado fallara
_LEE = frozenset({"read_notifications", "archivo_notificaciones", "read_notes", "list_tasks", "list_reminders", "que_hice", "historial",
                  "what_i_know", "ver_repetidos", "no_pude"})
_CLAUDE = re.compile(r"^Tuve un problema al consultar a Claude \((\w+)\)")


def motivo(out: str) -> str | None:
    """Por qué no se pudo, dicho corto; None si no fue un fallo."""
    out = " ".join((out or "").split())
    if len(out) > 600 or _SALIO.match(out) or not _FALLA.search(out[:300]) or _NORMAL.search(out):
        return None
    if "no confirmó" in out:
        return "el teléfono no confirmó"
    out = re.sub(r"^No pude (?:hacerlo|enviarlo|llamar|cambiarlo):\s*", "", out)
    out = re.sub(r"\s*(?:Dile|Díselo|Pídele|Que el usuario)\b.*$", "", out)   # lo que era para el modelo
    return limpia(out, 140).rstrip(".") or None


def _de_lectura(out: str) -> str | None:
    """Lo que trae texto de terceros (un correo, una página, lo que respondió una app) puede decir «no respondió» sin que nada falle, y
    su texto no debe llegar a la nota ni a Duet: solo cuenta la frase con que empieza el propio hub, y se anota sin citarla."""
    if out.startswith("Se lo pedí al teléfono, pero no confirmó"):
        return "el teléfono no confirmó"
    m = re.match(r"No pude (?:leer|buscar|revisar|abrir|consultar)\b", out)
    if m:
        return "no se pudo leer"
    app = next((n for n in APPS.values() if out.startswith((f"{n} no lo hizo:", f"{n} no pudo:", f"{n} no respondió"))), None)
    return f"{app} no pudo" if app and motivo(out) else None


def limpia(text: str, size: int) -> str:
    """Una línea corta, sin datos sensibles, códigos, ligas ni números largos."""
    text = " ".join((text or "").split())
    if is_sensitive(text) or has_code(text):
        return OCULTO
    text = re.sub(r"\$\s?[\d,.]*\d", "$…", re.sub(r"https?://\S+", "(liga)", text))
    text = re.sub(r"\d[\d -]{5,}\d", "…", text).replace("«", "").replace("»", "")
    return text if len(text) <= size else text[:size].rsplit(" ", 1)[0] + "…"


def _lunes(d: date) -> date:
    return d - timedelta(days=d.weekday())


class Bloqueos:
    def __init__(self, store, now: Callable[[], datetime] = datetime.now, fuera: Callable[[], bool] = lambda: False):
        """[fuera]: el turno leyó algo de terceros: entonces lo pedido es lo que él dijo, no lo que escriba el modelo."""
        self._store, self._now, self._fuera = store, now, fuera
        self._lock = threading.Lock()
        self._hilo: int | None = None           # el hilo del turno que él pidió; el resumen automático no cuenta
        self._turno: dict[str, tuple[str, str]] = {}   # herramienta → (qué, por qué)
        self._no_antes: datetime | None = None

    # ---- durante el turno

    def abre(self) -> None:
        self._hilo, self._turno = threading.get_ident(), {}

    def cierra(self, dicho: str, respuesta: str) -> None:
        """Al terminar el turno: lo que quedó sin poderse va a la nota."""
        pendientes, self._turno, self._hilo = list(self._turno.items()), {}, None
        if not pendientes:
            m = _CLAUDE.match(respuesta or "")
            if m:
                pendientes = [("claude", ("", "Claude rechazó la clave o no hay saldo" if "saldo" in respuesta else "Claude no respondió"))]
            elif (respuesta or "").strip().endswith("No pude completar eso."):
                pendientes = [("claude", ("", "no alcancé a completarlo"))]
        for clave, (que, por_que) in pendientes[:MAX_TURNO]:
            try:
                self.anota(que or dicho, por_que, clave)
            except Exception:   # llevar la cuenta nunca debe estropear la respuesta
                logging.exception("no pude anotar un bloqueo")

    def _falla(self, clave: str, que: str, por_que: str) -> None:
        if self._hilo == threading.get_ident():
            self._turno[clave] = (que, por_que)

    def del_telefono(self, pregunta: str, respuesta: str) -> None:
        """Dijo que sí y el teléfono no pudo (o no contestó)."""
        por_que = motivo(respuesta)
        if por_que:
            m = re.match(r"Para ([^:]{1,60}): ", pregunta)   # el mensaje es privado: basta con a quién era
            self._falla("si:" + pregunta.split(" ", 1)[0], f"mandarle un mensaje a {m[1]}" if m else pregunta.strip("¿?"), por_que)

    def watch(self, tools: list[Tool]) -> list[Tool]:
        """Las mismas herramientas; si una falla se recuerda hasta el final del turno, por si luego sí sale."""
        def wrap(t: Tool) -> Callable[..., str]:
            def run(**kwargs):
                try:
                    out = t.fn(**kwargs)
                except (ValueError, TypeError):   # datos mal puestos por el modelo, o ya hay otra pregunta esperando
                    raise
                except Exception as e:
                    self._falla(t.name, "", limpia(str(e), 140) or type(e).__name__)
                    raise
                por_que = motivo(str(out)) if not es_de_fuera(t.name) else _de_lectura(str(out))
                if por_que:
                    self._falla(t.name, "", por_que)
                elif self._hilo == threading.get_ident():
                    self._turno.pop(t.name, None)
                return out
            return run
        return [t if t.name in _LEE else replace(t, fn=wrap(t)) for t in tools]

    def tools(self) -> list[Tool]:
        def no_pude(que: str, por_que: str) -> str:
            self._falla("no_pude", "" if self._fuera() else que, limpia(por_que, 140) or "no tengo cómo")
            return "Anotado. Dile en una frase que no puedes y por qué."
        return [Tool("no_pude", "Deja anotado que algo que el usuario pidió no se puede con tus herramientas (no existe la función o el acceso). "
                     "No la uses si falta un dato, no hubo resultados o él dijo que no.", obj(que=1, por_que=1), no_pude)]

    # ---- la nota de la semana

    def _lee(self) -> dict:
        try:
            v = json.loads(self._store.setting("bloqueos") or "{}")
            return v if isinstance(v, dict) else {}
        except ValueError:
            return {}

    def _guarda(self, v: dict) -> None:
        self._store.set_setting("bloqueos", json.dumps(dict(sorted(v.items())[-SEMANAS:]), ensure_ascii=False))

    @staticmethod
    def _renglon(f: dict) -> str:
        at = datetime.fromisoformat(f["at"])
        veces = f" ({f['veces']} veces)" if f["veces"] > 1 else ""
        return f"- {at:%d/%m %H:%M}: «{f['que']}». {f['por_que'][:1].upper() + f['por_que'][1:]}.{veces}"

    def anota(self, que: str, por_que: str, clave: str) -> None:
        """Un renglón nuevo, o uno más en la cuenta si es el mismo fallo. Se corrige solo ese renglón: lo que él cambie a mano se queda."""
        now = self._now()
        lunes = _lunes(now.date()).isoformat()
        with self._lock:
            todo = self._lee()
            semana = todo.setdefault(lunes, {"nota": None, "filas": []})
            fila = next((f for f in semana["filas"] if (f["clave"], f["por_que"]) == (clave, por_que) and not f.get("enviado")), None)
            antes = self._renglon(fila) if fila else None
            if fila:
                fila["veces"] += 1
            elif len(semana["filas"]) >= MAX_RENGLONES:
                return
            else:
                fila = {"clave": clave, "que": limpia(que, 120), "por_que": por_que, "veces": 1, "at": now.isoformat(timespec="minutes")}
                semana["filas"].append(fila)
            nota = self._store.note(semana["nota"]) if semana["nota"] else None
            text = nota["text"] if nota else f"Aurora no pudo · semana del {self._dia(lunes)}"
            nuevo = self._renglon(fila)
            text = text.replace(antes, nuevo, 1) if antes and antes in text else f"{text}\n{nuevo}"
            semana["nota"] = self._store.program_note(text, nota["id"] if nota else None)
            self._guarda(todo)

    @staticmethod
    def _dia(iso: str) -> str:
        return fecha(date.fromisoformat(iso)).split(" ", 1)[1]

    # ---- el domingo, a Duet

    def manda(self, tunnel) -> bool:
        """Una vez por semana, desde el domingo a las 17:00 (o al prender la PC después). Si no se puede, queda pendiente."""
        now = self._now()
        if self._no_antes is not None and now < self._no_antes:
            return False
        domingo = now.date() - timedelta(days=(now.weekday() - ENVIO[0]) % 7)
        corte = datetime.combine(domingo, datetime.min.time()).replace(hour=ENVIO[1])
        if corte > now:
            corte -= timedelta(days=7)
        semana = _lunes(corte.date()).isoformat()
        if self._store.setting("bloqueos_enviado") >= semana:
            return False
        with self._lock:
            todo = self._lee()
            filas = [f for s in todo.values() for f in s["filas"] if not f.get("enviado") and datetime.fromisoformat(f["at"]) <= corte]
        if not filas:
            self._store.set_setting("bloqueos_enviado", semana)
            return False
        if not tunnel.ready:
            return False
        asunto = f"Lo que Aurora no pudo, semana del {self._dia(semana)}"
        try:
            # si la vez pasada se cortó sin saber si llegó, la página ya puede estar: no se deja dos veces
            if not tunnel.already_left(f"Para Duet · dato · {asunto}"):
                out = tunnel.to_duet("dato", asunto, "\n".join(self._renglon(f) for f in filas))
                if not out.startswith("Página creada"):
                    raise RuntimeError(out)
        except Exception:
            logging.warning("No pude mandarle a Duet lo que no se pudo; reintento en un rato", exc_info=True)
            self._no_antes = now + ESPERA
            return False
        with self._lock:
            todo = self._lee()
            for s in todo.values():
                for f in s["filas"]:
                    if datetime.fromisoformat(f["at"]) <= corte:
                        f["enviado"] = True
            self._store.set_setting("bloqueos_enviado", semana)
            self._guarda(todo)
        return True
