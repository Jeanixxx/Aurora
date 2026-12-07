"""Arranque del hub. La clave de Claude vive SOLO aquí: variable ANTHROPIC_API_KEY."""
import os
import threading
import time
from collections import deque
from datetime import datetime

import anthropic
import uvicorn

from .agent import Agent, build_tools
from .api import create_app
from .calendar import GoogleCalendar
from .config import Config
from .inbox import Inbox
from .reply_gate import ReplyGate
from .scheduler import Scheduler
from .store import Store


def build_app(db_path: str = "aurora.db"):
    cfg, commands = Config(), deque()
    inbox = Inbox(cfg)
    gate = ReplyGate(lambda chat, text: commands.append({"type": "reply", "chat": chat, "text": text}))
    sched = Scheduler(Store(db_path), lambda r: commands.append({"type": "speak", "text": f"Recordatorio: {r.text}"}))
    agent = Agent(anthropic.Anthropic(), build_tools(sched, inbox, GoogleCalendar(), gate), cfg)

    def loop():
        while True:
            sched.tick(datetime.now())
            time.sleep(15)

    threading.Thread(target=loop, daemon=True).start()
    return create_app(agent, inbox, gate, commands, token=os.environ["AURORA_TOKEN"])  # obligatorio: el hub escucha en la red local


if __name__ == "__main__":
    uvicorn.run(build_app(), host="0.0.0.0", port=8765)
