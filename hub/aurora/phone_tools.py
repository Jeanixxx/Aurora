import json
from datetime import datetime
from typing import Callable

from .finance import describe
from .learning import Habits, music_app, name_from
from .tools import Tool, obj as _obj
from .outbox import Outbox, partial
from .reply_gate import ReplyGate

MEDIA = {"play": "reproducir", "pause": "pausar", "next": "siguiente", "previous": "anterior"}


def phone_tools(outbox: Outbox, gate: ReplyGate, wait: float = 8.0, now: Callable[[], datetime] = datetime.now,
                habits: Habits | None = None) -> list[Tool]:
    """Acciones del teléfono que solo se dan por hechas cuando el teléfono lo confirma."""

    def run(cmd: dict, done: str) -> str:
        cid = outbox.push(cmd)
        res = outbox.wait(cid, wait)
        if res is None:
            return "Se lo pedí al teléfono, pero no confirmó. No puedo asegurar que se haya hecho."
        ok, detail = res
        if ok:
            return partial(detail) or done
        return f"No pude hacerlo: {detail}"

    def navigate(destination: str) -> str:
        return run({"type": "navigate", "destination": destination}, f"Abrí la navegación a {destination}.")

    def media(action: str) -> str:
        if action not in MEDIA:
            return f"No entiendo esa acción. Usa una de: {', '.join(MEDIA)}."
        return run({"type": "media", "action": action}, f"Listo: {MEDIA[action]}.")

    def call(contact: str) -> str:
        # un alias aprendido solo cambia a QUIÉN se propone; la pregunta nombra al contacto real y el sí sigue siendo obligatorio
        target = (habits.contact_for(contact) if habits else None) or contact
        learn = (lambda detail: habits.note_alias(contact, name_from(detail))) if habits else None
        # solo se PROPONE: la llamada se hace cuando el usuario dice sí (lo decide el código, no el modelo)
        q = gate.propose(f"¿Llamo a {target}?", lambda: outbox.push({"type": "call", "contact": target}),
                         ok=f"Llamando a {target}.", fail="No pude llamar", learn=learn, verb="call")
        return f"Llamada NO iniciada todavía. Pregúntale al usuario exactamente: {q}"

    APP_NAME = {"spotify": "Spotify", "youtube": "YouTube", "youtube_music": "YouTube Music"}

    def play_music(query: str, app: str = "") -> str:
        # la app exacta la elige el código por lo que el usuario nombró: Spotify por defecto, YouTube es YouTube, nunca otra a escondidas
        chosen = music_app(app)
        if chosen is None:
            return "Solo puedo poner música en Spotify, YouTube o YouTube Music. Dile al usuario cuál prefiere."
        cid = outbox.push({"type": "music", "query": query, "app": chosen})
        res = outbox.wait(cid, wait)
        if res is None:
            return "Se lo pedí al teléfono, pero no confirmó. No puedo asegurar que se haya hecho."
        ok, detail = res
        if ok:
            return partial(detail) or f"Listo, busqué música «{query}» en {APP_NAME[chosen]}."
        if detail.startswith("no_instalada"):
            return f"{APP_NAME[chosen]} no está instalada en el teléfono; no abrí otra app."
        return f"No pude hacerlo: {detail}"

    def open_app(name: str) -> str:
        return run({"type": "open_app", "name": name}, f"Abrí {name}.")

    ABACO_FAIL = {
        "no_instalada": "Ábaco no está instalada en el teléfono.",
        "apagada": "En Ábaco hay que activar Ajustes → Compartir con Aurora para que yo pueda consultar tus movimientos.",
        "vacia": "Ábaco aún no tiene una copia lista: abre Ábaco una vez y vuelve a preguntarme.",
    }

    def consultar_abaco(periodo: str = "mes", categoria: str = "", buscar: str = "") -> str:
        """Solo lectura: pide al teléfono la copia de Ábaco y la resume. Nunca modifica nada."""
        cid = outbox.push({"type": "abaco"})
        res = outbox.wait(cid, wait)
        if res is None:
            return "Se lo pedí al teléfono, pero no confirmó. No puedo asegurar los datos de Ábaco."
        ok, detail = res
        if not ok:
            return ABACO_FAIL.get(detail, f"No pude leer Ábaco: {detail}")
        try:
            return describe(json.loads(detail), now(), periodo, categoria, buscar)
        except (ValueError, KeyError, TypeError):
            return "No pude leer la copia de Ábaco (formato inesperado)."

    abaco_schema = {"type": "object", "properties": {
        "periodo": {"type": "string", "enum": ["hoy", "semana", "mes", "todo"], "description": "Rango de los movimientos; por defecto el mes actual."},
        "categoria": {"type": "string", "description": "Filtrar por categoría, p. ej. comida (opcional)."},
        "buscar": {"type": "string", "description": "Texto dentro de la descripción del movimiento (opcional)."},
    }, "required": []}

    return [
        Tool("consultar_abaco", "Consulta tus finanzas en la app Ábaco (solo lectura): saldos, deudas, presupuestos y movimientos. Úsala para preguntas de dinero; no inventes cifras.", abaco_schema, consultar_abaco),
        Tool("call", "Prepara una llamada a un contacto o número; no llama: el sistema la hace cuando el usuario confirme.", _obj(contact=1), call),
        Tool("play_music", "Busca y reproduce música. query: artista, canción o ambiente. app: solo si el usuario nombró una (Spotify, YouTube o YouTube Music); vacío = Spotify. Nunca elijas otra por tu cuenta.",
             {"type": "object", "properties": {"query": {"type": "string"}, "app": {"type": "string"}}, "required": ["query"]}, play_music),
        Tool("open_app", "Abre una app instalada por su nombre (WhatsApp, Notas…). Solo la abre, no actúa dentro de ella.", _obj(name=1), open_app),
        Tool("navigate", "Abre la navegación (Google Maps) hacia un destino o dirección.", _obj(destination=1), navigate),
        Tool("media", "Controla la música del teléfono. action: play, pause, next o previous.", _obj(action=1), media),
    ]
