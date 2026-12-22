"""0.32 (fase 4 del plan): el copiloto de reserva. Un modelo chico en la PC de Jean (llama.cpp, «llama-server» con
--jinja) que contesta cuando Claude no puede y lo que pidió no cabe en una regla (reglas.py).

Habla la API de chat de OpenAI que da llama-server (/v1/chat/completions, con herramientas). Solo ve un puñado de
herramientas de la agenda (LOCALES); las que preguntan antes (ReplyGate) siguen preguntando, porque el código decide, no el
modelo. Se enciende con AURORA_LOCAL_URL (p. ej. http://127.0.0.1:8081) en hub/.env; los pasos están en docs/modelo-local.md.
"""
from typing import Callable

from .tools import Tool

# las herramientas que ve el modelo local: leer y anotar en la agenda (un modelo de 4 mil millones se equivoca con 70)
LOCALES = ("add_task", "list_tasks", "complete_task", "set_reminder", "list_reminders", "add_note", "read_notes")
PASOS = 4          # vueltas de herramientas como máximo
ESPERA = 60.0      # segundos por respuesta (en una PC sin tarjeta de video un modelo chico tarda)
AVISO = "Con el modelo de la PC: "   # Jean sabe que no le contestó Claude


class ModeloLocal:
    def __init__(self, url: str, modelo: str = "", post: Callable[[str, dict, float], dict] | None = None,
                 contexto: Callable[[], str] = lambda: ""):
        self._url, self._modelo, self._contexto = url.rstrip("/"), modelo, contexto
        self._post = post or _post

    def responder(self, texto: str, herramientas: list[Tool]) -> str | None:
        """La respuesta del modelo local, usando solo [herramientas] de LOCALES; None si no respondió."""
        raise NotImplementedError


def _post(url: str, cuerpo: dict, espera: float) -> dict:
    import httpx
    r = httpx.post(url, json=cuerpo, timeout=espera)
    r.raise_for_status()
    return r.json()
