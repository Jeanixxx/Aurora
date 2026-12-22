"""0.32 (fase 4 del plan): Aurora sin Claude. Si Claude no contesta (sin internet, sin saldo, caído), lo sencillo se
resuelve con código: «agrega leche y pan a compras», «¿qué tengo que comprar?», «mis pendientes», «anota una nota: …».
Lo que no cabe en una regla va al modelo local de la PC si Jean lo encendió (modelo_local.py, llama.cpp); si no, Aurora
dice que Claude no responde, como siempre.

Las reglas usan las mismas herramientas que Claude, así que las mismas protecciones siguen: lo parecido a lo ya anotado
se pregunta (con la misma puerta, ReplyGate), y nada envía, llama, borra ni toca dinero.
"""
from dataclasses import dataclass

from .reply_gate import ReplyGate
from .tools import Tool


@dataclass(frozen=True)
class Plan:
    herramienta: str
    datos: dict


def entender(texto: str) -> list[Plan] | None:
    """Lo que pide [texto] en herramientas del hub, si es algo sencillo; None si no lo entiende una regla."""
    raise NotImplementedError


def a_voz(salida: str) -> str:
    """Lo que devolvió una herramienta (escrito para Claude) dicho para Jean: sin números internos ni notas al modelo."""
    raise NotImplementedError


class Respaldo:
    """Primero las reglas; si no, el modelo local; si tampoco, None (y Aurora dice que Claude no responde)."""

    def __init__(self, tools: list[Tool], gate: ReplyGate, local=None):
        self._tools, self._gate, self._local = {t.name: t for t in tools}, gate, local

    def atender(self, texto: str) -> str | None:
        raise NotImplementedError
