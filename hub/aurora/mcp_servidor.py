"""0.31: Aurora como servidor MCP (SDK oficial de Python), dentro de tu red y Tailscale, en /mcp del mismo hub.

Así otra IA tuya (Claude Code, Claude Desktop o lo que hable MCP) puede ver y anotar en tu agenda sin pasar por el túnel de
Notion. Entra con la misma contraseña del hub (cabecera «Authorization: Bearer …») y desde las mismas redes.

Lo que ofrece es poco a propósito: leer pendientes, compras, recordatorios y notas, y anotar cosas nuevas. Nada que borre,
envíe, llame o toque dinero. Si algo necesitaría el sí de Jean (por ejemplo, ya hay algo parecido apuntado), no se hace:
se responde que falta su confirmación. Lo que se anota queda en el historial como hecho «desde otra IA (MCP)».
"""
import logging
import re
import threading
from typing import Callable

from .tools import Tool

NOMBRE = "Aurora"
INSTRUCCIONES = ("Agenda personal de Jean (pendientes, compras, recordatorios y notas). Las fechas van en la hora de Ciudad "
                 "de México. Anotar es seguro; si algo pide el sí de Jean, no se hace y se dice.")
# las herramientas del hub que se ofrecen, con la forma que verá la otra IA
LEEN = ("pendientes", "recordatorios", "notas")
ANOTAN = ("anotar_pendiente", "poner_recordatorio", "anotar_nota")


_PREGUNTA = re.compile(r"Pregúntale(?: al usuario)?(?: exactamente)?:\s*(.+)", re.S)
_PARA_CLAUDE = re.compile(r"\s*(Dile al usuario[^.]*\.|Pregúntale[^.]*\.)")


def sin_preguntas(out: str) -> str:
    """Lo que el hub le diría a Claude, para otra IA: una pregunta pendiente se vuelve «no hecho, falta el sí de Jean»."""
    out = (out or "").strip()
    m = _PREGUNTA.search(out)
    if m or out.startswith("NO "):
        pregunta = m.group(1).strip() if m else out
        return f"No lo hice: esto necesita el sí de Jean y él no está en esta conversación ({pregunta})."
    return _PARA_CLAUDE.sub("", out).strip() or "Listo."


def crear(herramientas: list[Tool], version: str = "", origen: Callable[[], object] | None = None):
    """El servidor MCP con las herramientas de [herramientas] que sí se ofrecen (por nombre del hub)."""
    from mcp.server import MCPServer
    from mcp.types import ToolAnnotations

    from .store import origen as como
    por = {t.name: t for t in herramientas}
    lock = threading.Lock()   # una sola cosa a la vez, como la voz: la agenda no se pisa

    def usar(nombre: str, **datos) -> str:
        t = por.get(nombre)
        if t is None:
            return "Esa parte de Aurora no está encendida en este hub."
        with lock, como("mcp"):
            try:
                return sin_preguntas(str(t.fn(**{k: v for k, v in datos.items() if v not in ("", None)})))
            except Exception as e:   # la otra IA debe poder explicar el fallo; queda en hub.log
                log.warning("MCP: falló %s", nombre, exc_info=e)
                return f"No pude: {e}"

    def pendientes(lista: str = "", incluir_hechos: bool = False) -> str:
        """Los pendientes sin hacer, con su número y su día. lista="compras": solo la lista de compras, por pasillo."""
        return usar("list_tasks", lista="compras" if lista.strip().lower() == "compras" else "", incluir_hechos=incluir_hechos)

    def recordatorios(incluir_hechos: bool = False) -> str:
        """Los recordatorios que vienen (y los vencidos sin hacer), con su número, día y hora."""
        return usar("list_reminders", incluir_hechos=incluir_hechos)

    def notas(buscar: str = "") -> str:
        """Las notas de Jean; buscar: unas palabras para filtrar."""
        return usar("read_notes", buscar=buscar)

    def anotar_pendiente(texto: str, dia: str = "", hora: str = "", lista: str = "", tienda: str = "") -> str:
        """Agrega un pendiente. dia AAAA-MM-DD y hora HH:MM son opcionales (con hora suena). lista="compras" para algo
        que comprar, con la cantidad en el texto («2 kg de tortilla»); tienda solo si se sabe."""
        return usar("add_task", text=texto, dia=dia, hora=hora, lista="compras" if lista.strip().lower() == "compras" else "",
                    tienda=tienda)

    def poner_recordatorio(texto: str, cuando: str, repetir: str = "") -> str:
        """Un recordatorio que suena en el teléfono. cuando: AAAA-MM-DDTHH:MM, hora de Ciudad de México. repetir: daily,
        weekdays, weekly, biweekly o monthly (vacío = una vez)."""
        return usar("set_reminder", text=texto, due_iso=cuando, repeat=repetir)

    def anotar_nota(texto: str) -> str:
        """Guarda una nota (una idea o un dato suelto)."""
        return usar("add_note", text=texto, es_nota=True)

    s = MCPServer(NOMBRE, instructions=INSTRUCCIONES, version=version, log_level=None)
    leer = ToolAnnotations(readOnlyHint=True, destructiveHint=False, openWorldHint=False)
    anotar = ToolAnnotations(readOnlyHint=False, destructiveHint=False, idempotentHint=False, openWorldHint=False)
    for fn in (pendientes, recordatorios, notas):
        s.add_tool(fn, annotations=leer, structured_output=False)
    for fn in (anotar_pendiente, poner_recordatorio, anotar_nota):
        s.add_tool(fn, annotations=anotar, structured_output=False)
    return s


def app_http(servidor):
    """La app ASGI (Streamable HTTP, sin sesiones, respuestas JSON) que el hub monta en /mcp."""
    from mcp.server.transport_security import TransportSecuritySettings
    # la puerta del hub ya revisa red y contraseña; la revisión de «Host» del SDK rechazaría el nombre de Tailscale
    return servidor.streamable_http_app(streamable_http_path="/", stateless_http=True, json_response=True,
                                        transport_security=TransportSecuritySettings(enable_dns_rebinding_protection=False))


log = logging.getLogger("aurora.mcp")
