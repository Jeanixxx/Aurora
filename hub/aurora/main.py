"""Arranque del hub. La clave de Claude vive SOLO aquí: variable ANTHROPIC_API_KEY."""
import logging
import os
from logging.handlers import RotatingFileHandler
from pathlib import Path
import threading
import time
from datetime import datetime

import anthropic
import uvicorn

from . import __version__
from .agent import Agent
from .tools import build_tools, context_tools, memory_tools, task_tools
from .learning import Habits
from .lugar import en_su_lugar
from .phone_tools import phone_tools
from .api import create_app
from .app_links import Enlaces
from .chats import Chats
from .phone_calendar import PhoneCalendar
from .backup import backup_before_upgrade, backup_if_due
from .bloqueos import Bloqueos
from .config import Config
from .daily import DailySummary, daily_tools
from .dinero import Dinero, dinero_tools
from .prompts import MORNING_PROMPT
from .empujones import Coche, Empujones
from .env import load_env
from .hazlo import Hazlo, Redactor, escucha
from .google import GoogleConnector
from .eureka import Proposer, Sorter
from .guard import guard
from .hechas import Hechas
from .tunnel import Tunnel
from .inbox import Inbox
from .journal import Journal
from .mcp_clientes import herramientas_mcp, leer_archivo
from .mcp_servidor import crear as crear_mcp
from .modelo_local import ModeloLocal
from .reglas import Respaldo
from .when import reloj
from .notion import NotionConnector
from .olvido import olvida_todo
from .outbox import Outbox
from .reply_gate import ReplyGate
from .scheduler import Scheduler
from .store import Store
from .timbre import Timbre


def _require(name: str, hint: str) -> str:
    value = os.environ.get(name, "").strip()
    if not value:
        raise SystemExit(f"Falta la variable {name}. {hint}")
    return value


def build_app(db_path: str = "aurora.db"):
    load_env(os.path.join(os.path.dirname(os.path.abspath(db_path)), ".env"))  # opcional: hub/.env con las claves
    token = _require("AURORA_TOKEN", 'En PowerShell: $env:AURORA_TOKEN = Read-Host "Contraseña del hub" (o ponla en hub/.env)')
    if not token.isascii():
        raise SystemExit("La contraseña del hub debe ir sin acentos ni ñ (viaja en una cabecera HTTP).")
    if len(token) < 8:
        raise SystemExit("La contraseña del hub (AURORA_TOKEN) es muy corta: usa al menos 8 caracteres.")
    _require("ANTHROPIC_API_KEY", 'En PowerShell: $env:ANTHROPIC_API_KEY = Read-Host "Clave de Claude"')
    cfg, outbox = Config(), Outbox()
    gate = ReplyGate(lambda chat, text, app="": outbox.push({"type": "reply", "chat": chat, "text": text, **({"app": app} if app else {})}))
    # lo aprendido del usuario se respalda ANTES de que la versión nueva migre la base
    respaldos = Path(__file__).resolve().parent.parent / "respaldos"
    backup_before_upgrade(db_path, respaldos, __version__)
    store = Store(db_path)
    health = store.quick_check()
    if health != "ok":   # no se arregla sola: que quede escrito y a la vista, con los respaldos al lado
        logging.error("La base %s tiene daños (%s). Hay copias en hub\\respaldos; pídele a Claude que te ayude a restaurar.",
                      db_path, health)
    # 0.34 «just do it»: fecha sugerida y paso listo de cada pendiente (hazlo.py)
    hazlo = Hazlo(store, redactor=Redactor(anthropic.Anthropic(timeout=25.0, max_retries=0), cfg.model))
    store.on_task = hazlo.propone
    inbox = Inbox(cfg, store=store)   # guardadas en SQLite: reiniciar el hub no las borra
    habits = Habits(store)
    sched = Scheduler(store, lambda r, done: outbox.push({"type": "speak", "text": f"Recordatorio: {r.text}"}, on_delivered=done))
    notion = NotionConnector(os.environ.get("NOTION_TOKEN"), os.environ.get("NOTION_PARENT_PAGE_ID"))
    google = GoogleConnector(os.environ.get("GOOGLE_TOKEN_FILE") or "google_token.json", tz=cfg.timezone)
    api: dict = {}   # el resumen necesita el candado que vive en la API
    coche = Coche()
    empujones = Empujones(store, sched, lambda *a: api["app"].state.announce(*a), en_cita=PhoneCalendar(outbox).busy,
                          maneja=coche.maneja, espera_si=lambda: gate.pending() is not None)
    daily = DailySummary(store, lambda: empujones.con_resumen(lambda: api["app"].state.brief(MORNING_PROMPT)),
                         lambda text: outbox.push({"type": "speak", "text": text}))
    dinero = Dinero(outbox, store, maneja=coche.maneja)   # 0.34: cuánto puede gastar, si le alcanza y los avisos de dinero
    held: dict = {}
    heard = lambda: getattr(held.get("agent"), "heard", "")   # lo que dijo el usuario en este turno
    dicho = lambda: heard().split("\n\n(Nota del programa", 1)[0]   # 0.32.1: sin el texto de la pantalla, que es de terceros
    # 0.34: las apps de Jean (Ábaco incluido) y lo que Aurora hizo en ellas, para deshacerlo
    di = lambda frase: held["agent"].di(frase)   # «un momento», si algo tarda y se contesta en vivo
    enlaces = Enlaces(outbox, gate, fuera=lambda: held["agent"].leyo_terceros(), oido=dicho, hechas=Hechas(store), di=di, turno=lambda: held["agent"].paso()[0],
                       bloqueado=lambda: held["agent"].bloqueado)
    tools = (daily_tools(daily) + empujones.tools() + build_tools(sched, inbox, PhoneCalendar(outbox), gate, google.gcal_add if google.configured else None, heard=heard, chats=Chats(outbox))
             + memory_tools(store, gate, lambda: olvida_todo(store, inbox, held["agent"], respaldos)[1]) + context_tools(store) + task_tools(store, gate=gate, heard=heard) + phone_tools(outbox, gate, habits=habits, oido=dicho, enlaces=enlaces, di=di)
             + enlaces.tools()
             + dinero_tools(dinero) + notion.tools() + google.tools() + google.edit_tools(gate))
    tunnel = Tunnel(notion, store, sched, os.environ.get("DUET_BUZON_ID", ""), os.environ.get("DUET_CANAL_ID", ""))
    tools += tunnel.tools()
    # 0.31: servidores MCP que Jean conecte en hub/mcp.json (docs/mcp.md); lo que no cambia nada corre, lo demás pregunta
    mcp_file = os.environ.get("AURORA_MCP_FILE") or os.path.join(os.path.dirname(os.path.abspath(db_path)), "mcp.json")
    tools += herramientas_mcp(leer_archivo(mcp_file), gate)
    web = os.environ.get("AURORA_WEB", "1") != "0"  # búsqueda en internet de Claude; AURORA_WEB=0 la apaga
    # tras leer algo de fuera (correo, Notion, internet, avisos), agendar o escribir pide el sí del usuario
    tools = guard(tools, lambda: held["agent"], gate)
    tools = escucha(tools, dicho, lambda: held["agent"].read_outside())   # de quién es el texto de lo que se apunta
    tools = en_su_lugar(tools, lambda: held["agent"], dicho)   # 0.34: lo que va claramente en otro lado no se guarda como nota
    journal = Journal(store)
    tools = journal.watch(tools) + journal.tools()
    bloqueos = Bloqueos(store, fuera=lambda: held["agent"].read_outside())   # 0.34: lo que pidió y no se pudo
    tools = bloqueos.watch(tools) + bloqueos.tools()
    # 0.32: sin Claude, lo sencillo lo hacen reglas; lo demás, el modelo local de la PC si Jean lo encendió (AURORA_LOCAL_URL)
    local_url = os.environ.get("AURORA_LOCAL_URL", "").strip()
    local = ModeloLocal(local_url, os.environ.get("AURORA_LOCAL_MODEL", "").strip(),
                        contexto=lambda: f" Ahora es {datetime.now().isoformat(timespec='minutes')}; {reloj(datetime.now(), cfg.timezone)}"
                        ) if local_url else None
    respaldo = Respaldo(tools, gate, local)
    # con tiempo límite: una petición colgada no debe tener el candado del hub 10 minutos
    agent = held["agent"] = Agent(anthropic.Anthropic(timeout=90.0, max_retries=1), tools, cfg, memory=store.memories, web=web,
                                  history=store, respaldo=respaldo)

    def loop():
        while True:
            try:
                sched.tick(datetime.now())
            except Exception:
                logging.exception("fallo al disparar recordatorios")
            time.sleep(15)

    def summaries():   # aparte: armarlo tarda y no debe retrasar los recordatorios
        while True:
            try:
                backup_if_due(store, respaldos, datetime.now())
            except Exception:
                logging.exception("fallo al respaldar la base")
            try:
                if "app" in api:
                    daily.tick()
            except Exception:
                logging.exception("fallo al armar el resumen diario")
            try:
                dinero.tick()
            except Exception:
                logging.exception("fallo al revisar el dinero")
            time.sleep(30)

    def rondas(*vueltas):   # 0.34: lo que Aurora hace por su cuenta. Aparte: puede esperar a Claude, al teléfono o a Notion
        while True:
            for vuelta in vueltas:
                try:
                    vuelta()
                except Exception:
                    logging.exception("falló una ronda de fondo")
            time.sleep(30)

    threading.Thread(target=loop, daemon=True).start()
    threading.Thread(target=summaries, daemon=True).start()
    # 0.31: Aurora como servidor MCP en /mcp (AURORA_MCP=0 lo apaga). Sus herramientas tienen su propia puerta: lo que pediría
    # el sí de Jean se queda sin hacer y nunca llega a preguntarse en la voz
    mcp = None
    if os.environ.get("AURORA_MCP", "1").strip() != "0":
        quieta = ReplyGate(lambda chat, text: None)
        mcp = crear_mcp(build_tools(sched, inbox, PhoneCalendar(outbox), quieta) + task_tools(store, gate=quieta)
                        + memory_tools(store, quieta), __version__)
    timbre = Timbre(store)   # 0.31: ntfy despierta al teléfono cuando una orden espera (la dirección la registra la app)
    # 0.28: el hub solo contesta a tu red y a Tailscale (AURORA_SOLO_RED=0 lo apaga, p. ej. detrás de otro proxy)
    solo_red = os.environ.get("AURORA_SOLO_RED", "1").strip() != "0"
    api["app"] = create_app(agent, inbox, gate, outbox, token=token, mcp_token=os.environ.get("AURORA_MCP_TOKEN", "").strip(), connectors=[notion, google], store=store, sched=sched,
                      private_only=solo_red, timbre=timbre, mcp=mcp, respaldos=respaldos, dinero=dinero,
                      hazlo=hazlo, coche=coche, bloqueos=bloqueos,
                      proposer=Proposer(anthropic.Anthropic(timeout=25.0, max_retries=0), cfg.model),
                      sorter=Sorter(anthropic.Anthropic(timeout=25.0, max_retries=0), cfg.model), tunnel=tunnel,
                      info={"version": __version__, "model": cfg.model, "web": web, "tools": len(tools),
                            "mcp": mcp is not None, "modelo_local": bool(local_url)})  # obligatorio: el hub escucha en la red local
    dinero.avisa = api["app"].state.announce
    threading.Thread(target=rondas, args=(hazlo.tick, empujones.tick, lambda: tunnel.watch(api["app"].state.announce),
                                             lambda: bloqueos.manda(tunnel)), daemon=True).start()
    return api["app"]


def log_to_file(path: str = "hub.log") -> None:
    """Con el arranque automático la ventana va oculta: los errores tienen que quedar en algún lado.
    0.25: también una línea por llamada a Claude (tiempo y tamaño) y las peticiones lentas, para saber qué pasa sin adivinar."""
    handler = RotatingFileHandler(path, maxBytes=1_000_000, backupCount=3, encoding="utf-8")
    handler.setFormatter(logging.Formatter("%(asctime)s %(levelname)s %(name)s: %(message)s"))
    for h in (handler, logging.StreamHandler()):
        logging.getLogger().addHandler(h)
    logging.getLogger("aurora").setLevel(logging.INFO)


def listen_host() -> str:
    """AURORA_HOST elige en qué red escucha el hub (p. ej. solo la IP de Tailscale). Por omisión, todas, como siempre."""
    return os.environ.get("AURORA_HOST", "").strip() or "0.0.0.0"


if __name__ == "__main__":
    log_to_file()
    app = build_app()   # lee hub/.env (donde puede venir AURORA_HOST)
    uvicorn.run(app, host=listen_host(), port=8765)
