from dataclasses import dataclass
from datetime import datetime
from typing import Callable

from .calendar import Calendar
from .config import Config
from .inbox import Inbox
from .reply_gate import ReplyGate
from .scheduler import Scheduler

SYSTEM = (
    "Eres Aurora, asistente personal por voz. Responde en español, breve. "
    "Nunca envíes mensajes: solo prepara borradores con draft_reply con el texto "
    "exacto que el usuario dictó. Si una hora es ambigua (AM/PM), pregunta antes de agendar. "
    "Nunca digas que enviaste un mensaje: tras draft_reply solo pregunta si lo envía; el envío lo confirma el sistema. "
    "Si una notificación tiene el texto oculto, di que llegó algo sin inventar su contenido."
)


@dataclass
class Tool:
    name: str
    description: str
    schema: dict
    fn: Callable[..., str]


def _obj(**props):
    return {"type": "object", "properties": {k: {"type": "string"} for k in props}, "required": list(props)}


def build_tools(sched: Scheduler, inbox: Inbox, cal: Calendar, gate: ReplyGate) -> list[Tool]:
    def read_notifications() -> str:
        items = inbox.unread()
        if not items:
            return "Sin notificaciones."
        return "\n".join(
            f"[{n.app}] {n.chat or ''}: {n.text if n.text is not None else '(texto oculto)'}" for n in items
        )

    def set_reminder(text: str, due_iso: str) -> str:
        sched.schedule(text, datetime.fromisoformat(due_iso))
        return "Recordatorio creado."

    def add_event(title: str, start_iso: str, end_iso: str) -> str:
        cal.add_event(title, datetime.fromisoformat(start_iso), datetime.fromisoformat(end_iso))
        return "Cita agendada."

    def draft_reply(chat: str, text: str) -> str:
        return f"BORRADOR NO enviado. {gate.draft(chat, text)}"

    return [
        Tool("read_notifications", "Lee las notificaciones sin leer.", {"type": "object", "properties": {}}, read_notifications),
        Tool("set_reminder", "Crea un recordatorio o alarma. due_iso en ISO 8601.", _obj(text=1, due_iso=1), set_reminder),
        Tool("add_event", "Agenda una cita. Fechas en ISO 8601.", _obj(title=1, start_iso=1, end_iso=1), add_event),
        Tool("draft_reply", "Prepara un borrador; el usuario debe confirmar antes de enviarse.", _obj(chat=1, text=1), draft_reply),
    ]


class Agent:
    def __init__(self, client, tools: list[Tool], config: Config, max_steps: int = 6, now: Callable[[], datetime] = datetime.now):
        self._now = now
        self._client, self._tools, self._cfg, self._max = client, {t.name: t for t in tools}, config, max_steps
        self._schemas = [{"name": t.name, "description": t.description, "input_schema": t.schema} for t in tools]

    def handle(self, utterance: str) -> str:
        messages = [{"role": "user", "content": utterance}]
        for _ in range(self._max):
            r = self._client.messages.create(
                model=self._cfg.model, max_tokens=512, system=f"{SYSTEM} Ahora es {self._now().isoformat(timespec='minutes')} (zona {self._cfg.timezone}).", tools=self._schemas, messages=messages
            )
            if r.stop_reason != "tool_use":
                return "".join(b.text for b in r.content if b.type == "text")
            messages.append({"role": "assistant", "content": r.content})
            results = []
            for b in r.content:
                if b.type != "tool_use":
                    continue
                try:
                    out = self._tools[b.name].fn(**b.input)
                except Exception as e:  # el modelo debe poder explicar el fallo
                    out = f"Error: {e}"
                results.append({"type": "tool_result", "tool_use_id": b.id, "content": out})
            messages.append({"role": "user", "content": results})
        return "No pude completar eso."
