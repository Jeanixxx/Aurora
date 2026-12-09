"""Arranque del hub. La clave de Claude vive SOLO aquí: variable ANTHROPIC_API_KEY."""
import logging
import os
import threading
import time
from datetime import datetime

import anthropic
import uvicorn

from .agent import Agent, build_tools, memory_tools
from .phone_tools import phone_tools
from .api import create_app
from .phone_calendar import PhoneCalendar
from .config import Config
from .google import GoogleConnector
from .inbox import Inbox
from .notion import NotionConnector
from .outbox import Outbox
from .reply_gate import ReplyGate
from .scheduler import Scheduler
from .store import Store


def _require(name: str, hint: str) -> str:
    value = os.environ.get(name, "").strip()
    if not value:
        raise SystemExit(f"Falta la variable {name}. {hint}")
    return value


def build_app(db_path: str = "aurora.db"):
    token = _require("AURORA_TOKEN", 'En PowerShell: $env:AURORA_TOKEN = Read-Host "Contraseña del hub"')
    _require("ANTHROPIC_API_KEY", 'En PowerShell: $env:ANTHROPIC_API_KEY = Read-Host "Clave de Claude"')
    cfg, outbox = Config(), Outbox()
    inbox = Inbox(cfg)
    gate = ReplyGate(lambda chat, text: outbox.push({"type": "reply", "chat": chat, "text": text}))
    store = Store(db_path)
    sched = Scheduler(store, lambda r: outbox.push({"type": "speak", "text": f"Recordatorio: {r.text}"}))
    notion = NotionConnector(os.environ.get("NOTION_TOKEN"), os.environ.get("NOTION_PARENT_PAGE_ID"))
    google = GoogleConnector(os.environ.get("GOOGLE_TOKEN_FILE", "google_token.json"), tz=cfg.timezone)
    tools = (build_tools(sched, inbox, PhoneCalendar(outbox), gate) + memory_tools(store) + phone_tools(outbox)
             + notion.tools() + google.tools())
    web = os.environ.get("AURORA_WEB", "1") != "0"  # búsqueda en internet de Claude; AURORA_WEB=0 la apaga
    agent = Agent(anthropic.Anthropic(), tools, cfg, memory=store.memories, web=web)

    def loop():
        while True:
            try:
                sched.tick(datetime.now())
            except Exception:
                logging.exception("fallo al disparar recordatorios")
            time.sleep(15)

    threading.Thread(target=loop, daemon=True).start()
    return create_app(agent, inbox, gate, outbox, token=token, connectors=[notion, google])  # obligatorio: el hub escucha en la red local


if __name__ == "__main__":
    uvicorn.run(build_app(), host="0.0.0.0", port=8765)
