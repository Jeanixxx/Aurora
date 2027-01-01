import json
import logging
import re
import time
from datetime import datetime, timedelta
from typing import Callable

from .config import Config
from .sentences import SentenceSplitter
from .prompts import BRIEF_PROMPT, MEMORY_NOTE, REMEMBER_NOTE, SYSTEM, VOICE_STYLE, WEB_NOTE
from .when import reloj
from .tools import Tool

RESULT_KEEP = 1500   # lo que se conserva de cada resultado de herramienta en la memoria de la conversación
MEMORY_BUDGET = 1500  # caracteres de datos del usuario que viajan en cada petición
KEEP_TURNS = 8       # turnos completos que Aurora recuerda (cada uno con sus herramientas)
# sin esta marca el modelo ve una afirmación suya sin herramienta que la respalde y la «corrige» diciendo que la inventó
PROGRAM_NOTE = ("(Nota del programa, no del usuario: la respuesta que sigue la escribió el programa de Aurora con lo que de verdad "
                "pasó en el teléfono. Es un hecho: no la desmientas ni digas que no ocurrió.)")
FORGET_AFTER = timedelta(hours=12)   # una conversación de ayer ya no viene al caso
# errores que sí se arreglan revisando la cuenta o la clave
_ACCOUNT_ERRORS = ("AuthenticationError", "PermissionDeniedError")

def _log_usage(r, seconds: float) -> None:
    """Una línea por llamada a Claude en hub.log: cuánto tardó y cuánto se mandó (y cuánto salió de la caché)."""
    u = getattr(r, "usage", None)
    if u is None:
        return
    cached, wrote = getattr(u, "cache_read_input_tokens", 0) or 0, getattr(u, "cache_creation_input_tokens", 0) or 0
    logging.getLogger("aurora.claude").info("Claude: %.1f s, entrada %s (+%s de caché, %s guardados), salida %s, fin %s", seconds,
                                            getattr(u, "input_tokens", "?"), cached, wrote, getattr(u, "output_tokens", "?"),
                                            getattr(r, "stop_reason", "?"))


def _llamadas(mensajes: list[dict]) -> list[tuple[str, dict]]:
    """Las herramientas que se usaron en estos mensajes con lo que se les pidió, en orden."""
    return [(b["name"], b.get("input") or {}) for m in mensajes if m["role"] == "assistant" and isinstance(m["content"], list)
            for b in m["content"] if isinstance(b, dict) and b.get("type") == "tool_use"]


def _de_terceros(llamadas: list[tuple[str, dict]]) -> bool:
    """0.34: ¿alguna trajo texto de terceros? El catálogo de las apps de Jean y lo que se escribe en ellas (app_links.trae_texto) no cuenta."""
    from .app_links import trae_texto
    from .guard import es_de_fuera
    propia = lambda n, a: n == "apps_conectadas" or (n == "usar_app" and not trae_texto(a.get("app"), a.get("herramienta")))
    return any(es_de_fuera(n) and not propia(n, a) for n, a in llamadas)


# cómo empieza la respuesta de una herramienta que sí cambió algo (las frases son del código del hub, no del modelo)
_HECHO = ("Recordatorio #", "Cambiado", "Cita agendada", "Lo puse", "Listo", "Hecho", "HECHO", "Marcado hecho", "Movido", "Anoté", "Guardé",
          "Olvidé", "Fijé", "Desfijé", "Quité", "Entró", "Salió", "Abrí")
_PREGUNTA = re.compile(r"(?:Pregúntale al usuario exactamente:|^BORRADOR NO enviado\.) (.+)", re.S)
SIN_RESPUESTA = "No me llegó la respuesta. ¿Me lo repite, por favor?"


def _sin_texto(trace: list[dict]) -> str:
    """0.34: Claude terminó sin decir nada. Lo que se dice sale de lo que de verdad pasó, no de un «Listo.» a ciegas: la pregunta que
    quedó esperando el sí, que quedó hecho (si alguna herramienta cambió algo) o que no llegó respuesta."""
    from .guard import es_de_fuera
    salidas = [(n, str(b.get("content", ""))) for n, b in zip((n for n, _ in _llamadas(trace)), (
        b for m in trace if m["role"] == "user" and isinstance(m["content"], list) for b in m["content"] if b.get("type") == "tool_result"))]
    # lo que trae texto de terceros no habla por Aurora; de usar_app solo valen sus dos respuestas escritas por el hub
    propias = [out for n, out in salidas if not es_de_fuera(n) or (n == "usar_app" and out.startswith(("NO hecho", "HECHO")))]
    for out in reversed(propias):
        if q := _PREGUNTA.search(out):
            return q[1].strip()
    if any(out.startswith(_HECHO) for out in propias):
        return "Listo, ya quedó."
    return SIN_RESPUESTA


def _plain(content) -> list[dict]:
    """Bloques de un turno en forma simple y reenviable: texto y herramientas propias (sin bloques internos del servidor)."""
    out = []
    for b in content:
        d = b if isinstance(b, dict) else {k: getattr(b, k) for k in ("type", "text", "id", "name", "input") if hasattr(b, k)}
        if d.get("type") == "text":
            out.append({"type": "text", "text": d["text"]})
        elif d.get("type") == "tool_use":
            out.append({"type": "tool_use", "id": d["id"], "name": d["name"], "input": d["input"]})
        elif d.get("type") == "tool_result":
            out.append({**d, "content": str(d["content"])[:RESULT_KEEP]})
    return out


class Agent:
    def __init__(self, client, tools: list[Tool], config: Config, max_steps: int = 6, now: Callable[[], datetime] = datetime.now,
                 memory: Callable[[], list[str]] | None = None, web: bool = False, history=None, respaldo=None):
        self._now = now
        self._memory = memory
        self._web = web
        self.asked = False  # la última respuesta termina en pregunta: el usuario va a contestar
        self.heard = ""
        self._turno = 0
        self._trace: list[dict] = []
        self._en_vivo: Callable[[str], None] | None = None   # 0.34: por dónde se habla en este turno, si se contesta en vivo
        self._only: frozenset[str] | None = None
        self._web_used = False   # la búsqueda de internet corrió en este turno (bloques del servidor, no del trace)
        self.bloqueado = False   # 0.35: el teléfono estaba bloqueado al pedirlo: mover dinero pregunta (app_links.py)
        self._outside = False    # el turno trae texto de fuera desde el principio (lo que había en la pantalla)
        self._history = history   # dónde se guarda la conversación (con setting/set_setting); None = solo en memoria
        self._respaldo = respaldo   # 0.32: reglas y modelo local cuando Claude no contesta (reglas.py)
        self._ajenos: list[bool] = []   # 0.34: por cada turno guardado, si trajo texto de terceros (ver hay_texto_ajeno)
        self._turns: list[list[dict]] = self._restore()  # cada turno: pregunta, herramientas que de verdad usó y respuesta
        self._client, self._tools, self._cfg, self._max = client, {t.name: t for t in tools}, config, max_steps
        self._schemas = [{"name": t.name, "description": t.description, "input_schema": t.schema} for t in tools]
        if web:
            self._schemas.append({"type": "web_search_20250305", "name": "web_search", "max_uses": 3})

    def _restore(self) -> list[list[dict]]:
        if self._history is None:
            return []
        try:
            saved = json.loads(self._history.setting("conversation") or "{}")
            fresh = self._now() - datetime.fromisoformat(saved["at"]) < FORGET_AFTER
            turns = saved["turns"][-KEEP_TURNS:] if fresh else []
            marcas = saved.get("ajenos") or []   # una conversación guardada por un hub anterior no las trae: se deducen
            self._ajenos = list(map(bool, marcas[-len(turns):])) if turns and len(marcas) == len(saved["turns"]) else [
                _de_terceros(_llamadas(t)) for t in turns]
            return turns
        except (ValueError, KeyError, TypeError):
            return []

    def _save(self) -> None:
        if self._history is not None:
            self._history.set_setting("conversation", json.dumps({"at": self._now().isoformat(), "turns": self._turns, "ajenos": self._ajenos},
                                                                   ensure_ascii=False))

    def used_tools(self) -> list[str]:
        """Las herramientas que se usaron en la última respuesta, en orden."""
        return [n for n, _ in self.calls()]

    def calls(self) -> list[tuple[str, dict]]:
        """Las herramientas de la última respuesta con lo que se les pidió, en orden."""
        return _llamadas(self._trace)

    def paso(self) -> tuple[int, int]:
        """(turno, vuelta): para lo que solo puede pasar una vez por turno aunque el modelo llame varias herramientas (lugar.py)."""
        return self._turno, len(self._trace)

    def read_outside(self) -> bool:
        """En esta respuesta ya entró texto de terceros (correo, Notion, internet, avisos…): ver guard.py."""
        from .guard import es_de_fuera
        return self._web_used or self._outside or any(es_de_fuera(name) for name in self.used_tools())

    def leyo_terceros(self) -> bool:
        """0.32.1: como [read_outside], sin contar el catálogo de las apps de Jean ni lo que se escribe en ellas (app_links.trae_texto)."""
        return self._web_used or self._outside or _de_terceros(self.calls())

    def hay_texto_ajeno(self) -> bool:
        """0.34: ¿sigue en la conversación algún texto de terceros, de este turno o de los que aún se recuerdan (también tras
        reiniciar el hub)? Es más amplio que [leyo_terceros]: lo usa lo que se queda para siempre (la memoria)."""
        return self.leyo_terceros() or any(self._ajenos)

    def di(self, frase: str) -> None:
        """0.34: una frase mientras una herramienta tarda («un momento»). Solo si se contesta en vivo; no es parte de la respuesta."""
        if self._en_vivo is not None:
            self._en_vivo(frase)

    def forget(self) -> None:
        """Olvida la conversación que lleva en la cabeza (la guardada la borra el almacén)."""
        self._turns.clear()
        self._ajenos.clear()
        self._web_used = self._outside = False
        self._trace = []

    def brief(self, only: frozenset[str] | None = None) -> str:
        return self.handle(BRIEF_PROMPT, voice=True, remembered_as="(resumen al empezar el trayecto)", only=only)

    def handle(self, utterance: str, voice: bool = False, remembered_as: str | None = None,
               on_text: Callable[[str], None] | None = None, only: frozenset[str] | None = None, outside: bool = False,
               bloqueado: bool = False) -> str:
        """on_text recibe cada frase en cuanto está lista (para empezar a hablar sin esperar el final).
        only: las únicas herramientas permitidas en este turno (el código las impone, no el modelo)."""
        self.asked = False
        self._turno += 1
        self.heard = utterance   # lo que pidió el usuario en este turno (para revisar horas de madrugada en el código)
        self._web_used = False
        self._outside = outside
        self.bloqueado = bloqueado
        self._trace = []   # un mensaje en blanco no debe heredar las herramientas (ni la ventana) del turno anterior
        self._only = only
        if not utterance.strip():   # un mensaje vacío lo rechaza la API, y dejaría la conversación atorada
            return "Dime."
        heard: list[str] = []   # lo que de verdad se dijo en voz alta: eso es lo que se recuerda
        def say(s: str) -> None:
            heard.append(s)
            on_text(s)
        speak = say if on_text else None
        self._en_vivo = on_text
        try:
            try:
                reply = self._run(utterance, voice, speak)
            except Exception as e:
                # solo si la cuenta rechaza la búsqueda web y aún no se hizo ni se dijo nada: repetir el turno
                # tras una herramienta duplicaría recordatorios, eventos o música
                if not self._web or self._trace or heard or type(e).__name__ != "BadRequestError":
                    raise
                logging.warning("Búsqueda web desactivada porque la petición falló; reintentando sin ella", exc_info=True)
                self._web = False
                self._schemas = [t for t in self._schemas if t.get("type") != "web_search_20250305"]
                reply = self._run(utterance, voice, speak)
        except Exception as e:  # sin saldo, sin red, clave inválida...: nunca devolver un 500 crudo
            kind = type(e).__name__
            logging.error("Falló la consulta a Claude", exc_info=True)   # sin esto no hay forma de saber qué pasó
            # 0.32: sin Claude, lo sencillo lo resuelven las reglas o el modelo local. No si ya corrió algo, si ya se dijo
            # algo, si el pedido estaba mal hecho (no es falta de Claude) o si el turno trae texto de otra app
            if self._respaldo is not None and not self._trace and not heard and kind != "BadRequestError" and not outside:
                try:
                    alt = self._respaldo.atender(utterance)
                except Exception:
                    logging.exception("El respaldo sin Claude falló")
                    alt = None
                if alt:
                    self._remember([{"role": "user", "content": remembered_as or utterance},
                                    {"role": "assistant", "content": alt}])
                    self.asked = alt.rstrip().endswith("?")
                    return alt
            if kind == "BadRequestError" and self._turns:   # si lo que rechaza es el historial, no debe fallar para siempre
                self._turns.clear()
                self._ajenos.clear()
                self._save()
            sorry = f"Tuve un problema al consultar a Claude ({kind})."
            if kind in _ACCOUNT_ERRORS or "credit balance" in str(e):
                sorry += " Revisa el saldo y la clave en el hub."
            if self._trace:
                sorry += " Alcancé a usar una herramienta: pregúntame qué quedó antes de repetirlo."
            if self._trace:   # las herramientas sí corrieron: sin esto Aurora las olvidaría y las repetiría
                self._remember([{"role": "user", "content": remembered_as or utterance}, *self._trace, {"role": "assistant", "content": sorry}])
            return sorry
        if heard:
            reply = " ".join(heard)
        reply = reply.strip() or _sin_texto(self._trace)   # sin texto vacío en la conversación: la API rechazaría el siguiente turno
        self.asked = reply.rstrip().rstrip("\"»”)").endswith("?")
        self._remember([{"role": "user", "content": remembered_as or utterance}, *self._trace, {"role": "assistant", "content": reply}])
        return reply

    def remember_turn(self, user: str, reply: str, ajeno: bool = False) -> None:
        """Anota un intercambio que no pasó por el modelo (p. ej. «sí» → «Enviado.») para que no se contradiga después.
        [ajeno]: lo dicho cita texto de terceros (la oferta por un aviso)."""
        said = f"{user}\n{PROGRAM_NOTE}" if user.strip() else PROGRAM_NOTE
        self._remember([{"role": "user", "content": said}, {"role": "assistant", "content": reply.strip() or "Listo."}], ajeno)

    def _remember(self, turn: list[dict], ajeno: bool | None = None) -> None:
        self._turns.append(turn)
        self._ajenos.append(self.leyo_terceros() if ajeno is None else ajeno)
        del self._turns[:-KEEP_TURNS], self._ajenos[:-KEEP_TURNS]
        self._save()

    def _known(self) -> str:
        facts = self._memory() if self._memory else []
        if not facts:
            return ""
        picked: list[str] = []
        for f in reversed(facts):          # lo más reciente primero, dentro de un presupuesto para no inflar cada petición
            if sum(len(x) + 2 for x in picked) + len(f) > MEMORY_BUDGET:
                break
            picked.append(f)
        return MEMORY_NOTE + "; ".join(reversed(picked)) + "."

    def _clock(self) -> str:
        """La fecha y hora son contexto de fondo: sirven para agendar y calcular, no son tema de conversación."""
        return (
            f" Contexto interno (no lo menciones): ahora es {self._now().isoformat(timespec='minutes')}; "
            f"{reloj(self._now(), self._cfg.timezone)} "   # 0.27: con el nombre del día, para que «el viernes» o «mañana» no fallen
            "No menciones la hora ni la fecha salvo que el usuario las pregunte o las necesites para agendar; "
            "que la hayas dicho antes no es motivo para repetirla. "
            f"Funcionas con el modelo {self._cfg.model} de Anthropic; si te preguntan qué versión o modelo eres, dilo."
        )

    def _run(self, utterance: str, voice: bool = False, on_text: Callable[[str], None] | None = None) -> str:
        messages = [m for turn in self._turns for m in turn] + [{"role": "user", "content": utterance}]
        self._trace: list[dict] = []
        done = ""  # texto de partes anteriores cuando la respuesta se cortó por longitud
        splitter = SentenceSplitter()  # uno por turno: una frase cortada por longitud se completa con la continuación
        # fijo durante todo el turno: el razonamiento interno del modelo viaja firmado con estas instrucciones, y si cambian
        # a media respuesta (el minuto del reloj, un dato recién guardado) la API rechaza el turno con BadRequestError
        # 0.25, caché de prompt: herramientas + instrucciones fijas van primero y se marcan para reutilizarse (cuestan ~10 %
        # y llegan antes); lo que cambia (voz, datos del usuario, la hora) va después de la marca. El texto es el mismo de antes.
        system = [{"type": "text", "text": f"{SYSTEM}{REMEMBER_NOTE}{WEB_NOTE if self._web else ''}", "cache_control": {"type": "ephemeral"}},
                  {"type": "text", "text": f"{VOICE_STYLE if voice else ''}{self._known()}{self._clock()}"}]
        for _ in range(self._max + 2):
            args = dict(
                model=self._cfg.model, max_tokens=2048, system=system, tools=[s for s in self._schemas if self._only is None or s.get('name') in self._only], messages=messages
            )
            started = time.monotonic()
            r = self._stream(args, on_text, splitter) if on_text else self._client.messages.create(**args)
            _log_usage(r, time.monotonic() - started)
            if on_text and r.stop_reason != "max_tokens":
                rest = splitter.flush()
                if rest:
                    on_text(rest)
            if r.stop_reason == "max_tokens":  # no entregar una respuesta cortada a media frase: pedir que continúe
                part = "".join(b.text for b in r.content if b.type == "text")
                if not part.strip():  # se cortó dentro de una herramienta: un mensaje vacío lo rechazaría la API
                    if on_text:
                        rest = splitter.flush()
                        if rest:
                            on_text(rest)
                    return done + " No pude completar eso."
                done += part
                messages += [{"role": "assistant", "content": part}, {"role": "user", "content": "Continúa exactamente donde te quedaste."}]
                continue
            if any(getattr(b, "type", "") in ("server_tool_use", "web_search_tool_result") for b in r.content):
                self._web_used = True
            if r.stop_reason == "pause_turn":  # la búsqueda web de Claude sigue en curso: se le devuelve su propio avance
                messages.append({"role": "assistant", "content": r.content})
                continue
            if r.stop_reason != "tool_use":
                return done + "".join(b.text for b in r.content if b.type == "text")
            messages.append({"role": "assistant", "content": r.content})
            self._trace.append({"role": "assistant", "content": _plain(r.content)})
            results = []
            for b in r.content:
                if b.type != "tool_use":
                    continue
                if self._only is not None and b.name not in self._only:
                    out = "Error: esa herramienta no está permitida aquí; solo puedes consultar."
                else:
                    try:
                        out = self._tools[b.name].fn(**b.input)
                    except Exception as e:  # el modelo debe poder explicar el fallo; y queda en hub.log para arreglarlo
                        logging.warning("La herramienta %s falló", b.name, exc_info=e)
                        out = f"Error: {e}"
                results.append({"type": "tool_result", "tool_use_id": b.id, "content": out})
            messages.append({"role": "user", "content": results})
            self._trace.append({"role": "user", "content": _plain(results)})
        return "No pude completar eso."

    def _stream(self, args: dict, on_text: Callable[[str], None], splitter: SentenceSplitter):
        """Pide la respuesta en vivo y entrega cada frase completa apenas se forma."""
        with self._client.messages.stream(**args) as st:
            for chunk in st.text_stream:
                for sentence in splitter.feed(chunk):
                    on_text(sentence)
            return st.get_final_message()
