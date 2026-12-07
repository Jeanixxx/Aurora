from collections import deque
from datetime import datetime

from fastapi import FastAPI
from pydantic import BaseModel

from .agent import Agent
from .inbox import Inbox, Notification
from .reply_gate import ReplyGate


class NotificationIn(BaseModel):
    app: str
    chat: str | None = None
    text: str | None = None
    key: str
    ts: datetime


class Utterance(BaseModel):
    text: str


def create_app(agent: Agent, inbox: Inbox, gate: ReplyGate, commands: deque) -> FastAPI:
    api = FastAPI(title="Aurora hub")

    @api.post("/notifications")
    def notifications(n: NotificationIn):
        return {"accepted": inbox.ingest(Notification(**n.model_dump()))}

    @api.get("/commands")
    def get_commands():
        out = []
        while commands:
            out.append(commands.popleft())
        return out

    @api.post("/utterance")
    def utterance(u: Utterance):
        if gate.pending() is not None:  # lo siguiente que dice el usuario responde a la confirmación
            return {"reply": "Enviado." if gate.confirm(u.text) else "Cancelado, no envié nada."}
        return {"reply": agent.handle(u.text)}

    return api
