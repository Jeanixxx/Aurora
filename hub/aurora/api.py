import hmac
import threading
from datetime import datetime

from fastapi import Depends, FastAPI, Header, HTTPException
from pydantic import BaseModel

from .agent import Agent
from .connectors import Connector
from .inbox import Inbox, Notification
from .outbox import Outbox
from .reply_gate import ReplyGate


class NotificationIn(BaseModel):
    app: str
    chat: str | None = None
    text: str | None = None
    key: str
    ts: datetime


class Utterance(BaseModel):
    text: str
    voice: bool = False  # la respuesta se leerá en voz alta


class ResultIn(BaseModel):
    id: str
    ok: bool
    detail: str = ""


def create_app(agent: Agent, inbox: Inbox, gate: ReplyGate, outbox: Outbox, token: str | None = None,
               result_timeout: float = 12.0, connectors: list[Connector] = ()) -> FastAPI:
    def auth(authorization: str | None = Header(default=None)):
        if token is not None and not hmac.compare_digest(authorization or "", f"Bearer {token}"):
            raise HTTPException(status_code=401, detail="token inválido")

    api = FastAPI(title="Aurora hub", dependencies=[Depends(auth)])

    @api.get("/ping")
    def ping():
        return {"ok": True}

    @api.get("/connectors")
    def list_connectors():
        out = []
        for c in connectors:
            try:
                s = c.status()
                out.append({"id": s.id, "name": s.name, "state": s.state, "detail": s.detail})
            except Exception:
                out.append({"id": c.id, "name": c.name, "state": "off", "detail": "No pude comprobar la conexión"})
        return out

    @api.post("/notifications")
    def notifications(n: NotificationIn):
        return {"accepted": inbox.ingest(Notification(**n.model_dump()))}

    @api.get("/commands")
    def get_commands():
        return outbox.pop_all()

    @api.post("/results")
    def results(r: ResultIn):
        return {"recorded": outbox.report(r.id, r.ok, r.detail)}

    lock = threading.Lock()  # un solo usuario: las peticiones se atienden una por una (el agente y el borrador comparten estado)

    @api.post("/utterance")
    def utterance(u: Utterance):
        with lock:
            reply, asked = _answer(u)
            # awaiting: el usuario debe contestar (sí/no de un borrador, o una pregunta de Aurora)
            return {"reply": reply, "awaiting": gate.pending() is not None or (asked and u.voice)}

    @api.post("/briefing")
    def briefing():
        with lock:
            return {"reply": agent.brief(), "awaiting": False}

    def _noted(u: Utterance, reply: str) -> str:
        agent.remember_turn(u.text, reply)  # el agente debe saber cómo terminó el borrador para no contradecirse luego
        return reply

    def _answer(u: Utterance) -> tuple[str, bool]:
        dropped = False
        if gate.pending() is not None:  # lo siguiente que dice el usuario responde a la confirmación
            kind = gate.answer(u.text)
            if kind == "cancelled":
                return _noted(u, "Cancelado, no envié nada."), False
            if kind == "sent":
                res = outbox.wait(outbox.last_reply_id, result_timeout)  # esperar el acuse real del teléfono
                if res is None:
                    return _noted(u, "Se lo pedí al teléfono, pero no confirmó. No puedo asegurar que se haya enviado."), False
                ok, detail = res
                return _noted(u, "Enviado." if ok else f"No pude enviarlo: {detail}"), False
            dropped = True  # habló de otra cosa: el borrador se descarta y se atiende lo nuevo
        reply = agent.handle(u.text, voice=u.voice)
        return (f"Descarté el borrador. {reply}" if dropped else reply), agent.asked

    return api
