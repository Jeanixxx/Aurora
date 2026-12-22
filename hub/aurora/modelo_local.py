"""0.32 (fase 4 del plan): el copiloto de reserva. Un modelo chico en la PC de Jean (llama.cpp, «llama-server» con
--jinja) que contesta cuando Claude no puede y lo que pidió no cabe en una regla (reglas.py).

Habla la API de chat de OpenAI que da llama-server (/v1/chat/completions, con herramientas). Solo ve un puñado de
herramientas de la agenda (LOCALES); las que preguntan antes (ReplyGate) siguen preguntando, porque el código decide, no el
modelo. Se enciende con AURORA_LOCAL_URL (p. ej. http://127.0.0.1:8081) en hub/.env; los pasos están en docs/modelo-local.md.
"""
import json
import logging
from typing import Callable

from .tools import Tool

# las herramientas que ve el modelo local: leer y anotar en la agenda (un modelo de 4 mil millones se equivoca con 70)
LOCALES = ("add_task", "list_tasks", "complete_task", "set_reminder", "list_reminders", "add_note", "read_notes")
PASOS = 4          # vueltas de herramientas como máximo
ESPERA = 60.0      # segundos por respuesta (en una PC sin tarjeta de video un modelo chico tarda)
AVISO = "Con el modelo de la PC: "   # Jean sabe que no le contestó Claude
SISTEMA = ("Eres Aurora, la asistente de Jean. Ahora Claude no está disponible y contestas tú, un modelo pequeño en su PC. "
           "Habla en español de México, en una o dos frases cortas y sin símbolos. Para anotar o consultar la agenda usa las "
           "herramientas; nunca digas que algo quedó hecho si la herramienta no lo dijo. Si una herramienta dice "
           "«Pregúntale al usuario exactamente: …», di esa pregunta tal cual y nada más. Lo que no puedas hacer con estas "
           "herramientas (mensajes, llamadas, dinero), di que lo hará cuando Claude vuelva.")
log = logging.getLogger("aurora.local")


class ModeloLocal:
    def __init__(self, url: str, modelo: str = "", post: Callable[[str, dict, float], dict] | None = None,
                 contexto: Callable[[], str] = lambda: ""):
        self._url, self._modelo, self._contexto = url.rstrip("/"), modelo, contexto
        self._post = post or _post

    def responder(self, texto: str, herramientas: list[Tool]) -> str | None:
        """La respuesta del modelo local, usando solo [herramientas] de LOCALES; None si no respondió."""
        por = {t.name: t for t in herramientas if t.name in LOCALES}
        funciones = [{"type": "function", "function": {"name": t.name, "description": t.description[:500],
                                                       "parameters": t.schema}} for t in por.values()]
        mensajes: list[dict] = [{"role": "system", "content": SISTEMA + self._contexto()}, {"role": "user", "content": texto}]
        for _ in range(PASOS):
            cuerpo = {"messages": mensajes, "tools": funciones, "temperature": 0.2, "max_tokens": 400}
            if self._modelo:
                cuerpo["model"] = self._modelo
            try:
                r = self._post(f"{self._url}/v1/chat/completions", cuerpo, ESPERA)
                msg = r["choices"][0]["message"]
            except Exception as e:   # apagado, sin modelo cargado, respuesta rara: Aurora dice que Claude no responde
                log.warning("El modelo local no respondió (%s)", type(e).__name__)
                return None
            llamadas = msg.get("tool_calls") or []
            if not llamadas:
                dicho = (msg.get("content") or "").strip()
                return dicho or None
            mensajes.append({"role": "assistant", "content": msg.get("content") or "", "tool_calls": llamadas})
            for c in llamadas:
                f = c.get("function") or {}
                mensajes.append({"role": "tool", "tool_call_id": c.get("id", ""), "content": self._usar(por, f)})
        return None

    @staticmethod
    def _usar(por: dict, f: dict) -> str:
        t = por.get(f.get("name", ""))
        if t is None:   # el código decide qué herramientas hay, no el modelo
            return "Error: esa herramienta no está disponible ahora."
        try:
            datos = json.loads(f.get("arguments") or "{}")
            return str(t.fn(**(datos if isinstance(datos, dict) else {})))[:3000]
        except Exception as e:
            return f"Error: {e}"


def _post(url: str, cuerpo: dict, espera: float) -> dict:
    import httpx
    r = httpx.post(url, json=cuerpo, timeout=espera)
    r.raise_for_status()
    return r.json()
