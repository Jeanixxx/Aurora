from .tools import Tool, obj as _obj
from .outbox import Outbox
from .reply_gate import ReplyGate

MEDIA = {"play": "reproducir", "pause": "pausar", "next": "siguiente", "previous": "anterior"}


def phone_tools(outbox: Outbox, gate: ReplyGate, wait: float = 8.0) -> list[Tool]:
    """Acciones del teléfono que solo se dan por hechas cuando el teléfono lo confirma."""

    def run(cmd: dict, done: str) -> str:
        cid = outbox.push(cmd)
        res = outbox.wait(cid, wait)
        if res is None:
            return "Se lo pedí al teléfono, pero no confirmó. No puedo asegurar que se haya hecho."
        ok, detail = res
        return done if ok else f"No pude hacerlo: {detail}"

    def navigate(destination: str) -> str:
        return run({"type": "navigate", "destination": destination}, f"Abrí la navegación a {destination}.")

    def media(action: str) -> str:
        if action not in MEDIA:
            return f"No entiendo esa acción. Usa una de: {', '.join(MEDIA)}."
        return run({"type": "media", "action": action}, f"Listo: {MEDIA[action]}.")

    def call(contact: str) -> str:
        # solo se PROPONE: la llamada se hace cuando el usuario dice sí (lo decide el código, no el modelo)
        q = gate.propose(f"¿Llamo a {contact}?", lambda: outbox.push({"type": "call", "contact": contact}),
                         ok=f"Llamando a {contact}.", fail="No pude llamar")
        return f"Llamada NO iniciada todavía. Pregúntale al usuario exactamente: {q}"

    def play_music(query: str) -> str:
        return run({"type": "music", "query": query}, f"Listo, busqué música: {query}.")

    return [
        Tool("call", "Prepara una llamada a un contacto o número; no llama: el sistema la hace cuando el usuario confirme.", _obj(contact=1), call),
        Tool("play_music", "Busca y reproduce música en la app de música (Spotify, YouTube Music…). query: artista, canción o ambiente.", _obj(query=1), play_music),
        Tool("navigate", "Abre la navegación (Google Maps) hacia un destino o dirección.", _obj(destination=1), navigate),
        Tool("media", "Controla la música del teléfono. action: play, pause, next o previous.", _obj(action=1), media),
    ]
