"""0.31: Aurora como servidor MCP (SDK oficial de Python), dentro de tu red y Tailscale, en /mcp del mismo hub.

Así otra IA tuya (Claude Code, Claude Desktop o lo que hable MCP) puede ver y anotar en tu agenda sin pasar por el túnel de
Notion. Entra con la misma contraseña del hub (cabecera «Authorization: Bearer …») y desde las mismas redes.

Lo que ofrece es poco a propósito: leer pendientes, compras, recordatorios y notas, y anotar cosas nuevas. Nada que borre,
envíe, llame o toque dinero. Si algo necesitaría el sí de Jean (por ejemplo, ya hay algo parecido apuntado), no se hace:
se responde que falta su confirmación. Lo que se anota queda en el historial como hecho «desde otra IA (MCP)».
"""
from typing import Callable

from .tools import Tool

NOMBRE = "Aurora"
INSTRUCCIONES = ("Agenda personal de Jean (pendientes, compras, recordatorios y notas). Las fechas van en la hora de Ciudad "
                 "de México. Anotar es seguro; si algo pide el sí de Jean, no se hace y se dice.")
# las herramientas del hub que se ofrecen, con la forma que verá la otra IA
LEEN = ("pendientes", "recordatorios", "notas")
ANOTAN = ("anotar_pendiente", "poner_recordatorio", "anotar_nota")


def sin_preguntas(out: str) -> str:
    """Lo que el hub le diría a Claude, para otra IA: una pregunta pendiente se vuelve «no hecho, falta el sí de Jean»."""
    raise NotImplementedError


def crear(herramientas: list[Tool], version: str = "", origen: Callable[[], object] | None = None):
    """El servidor MCP con las herramientas de [herramientas] que sí se ofrecen (por nombre del hub)."""
    raise NotImplementedError


def app_http(servidor):
    """La app ASGI (Streamable HTTP, sin sesiones, respuestas JSON) que el hub monta en /mcp."""
    raise NotImplementedError
