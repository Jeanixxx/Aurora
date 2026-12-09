from dataclasses import dataclass
from datetime import datetime
from typing import Callable

from .calendar import Calendar
from .inbox import Inbox
from .reply_gate import ReplyGate
from .scheduler import Scheduler


@dataclass
class Tool:
    name: str
    description: str
    schema: dict
    fn: Callable[..., str]


def obj(**props):
    return {"type": "object", "properties": {k: {"type": "string"} for k in props}, "required": list(props)}


def naive(iso: str) -> datetime:
    """El hub trabaja con hora local sin zona: si Claude manda un offset, se conserva la hora de pared."""
    return datetime.fromisoformat(iso).replace(tzinfo=None)


def build_tools(sched: Scheduler, inbox: Inbox, cal: Calendar, gate: ReplyGate) -> list[Tool]:
    def read_notifications() -> str:
        items = inbox.unread()
        if not items:
            return "Sin notificaciones."
        return "\n".join(
            f"[{n.app}] {n.chat or ''}: {n.text if n.text is not None else '(texto oculto)'}" for n in items
        )

    def set_reminder(text: str, due_iso: str) -> str:
        sched.schedule(text, naive(due_iso))
        return "Recordatorio creado."

    def add_event(title: str, start_iso: str, end_iso: str) -> str:
        cal.add_event(title, naive(start_iso), naive(end_iso))
        return "Cita agendada."

    def draft_reply(chat: str, text: str) -> str:
        return f"BORRADOR NO enviado. {gate.draft(chat, text)}"

    def list_reminders() -> str:
        items = sched.pending()
        if not items:
            return "No hay recordatorios pendientes."
        return "\n".join(f"{r.due:%Y-%m-%d %H:%M} {r.text}" for r in items)

    return [
        Tool("list_reminders", "Lista los recordatorios pendientes.", {"type": "object", "properties": {}}, list_reminders),
        Tool("read_notifications", "Lee las notificaciones sin leer.", {"type": "object", "properties": {}}, read_notifications),
        Tool("set_reminder", "Crea un recordatorio o alarma. due_iso en ISO 8601.", obj(text=1, due_iso=1), set_reminder),
        Tool("add_event", "Agenda una cita. Fechas en ISO 8601.", obj(title=1, start_iso=1, end_iso=1), add_event),
        Tool("draft_reply", "Prepara un borrador; el usuario debe confirmar antes de enviarse.", obj(chat=1, text=1), draft_reply),
    ]


def memory_tools(store) -> list[Tool]:
    def remember(text: str) -> str:
        store.add_memory(text)
        return "Guardé eso."

    def forget(text: str) -> str:
        n = store.forget_memory(text)
        return "Olvidé eso." if n else "No encontré nada parecido para olvidar."

    def add_note(text: str) -> str:
        store.add_note(text)
        return "Anoté eso."

    def read_notes() -> str:
        notes = store.notes()
        return "\n".join(notes) if notes else "No tienes notas."

    return [
        Tool("add_note", "Anota una idea, tarea o pendiente suelto que el usuario dicta en voz alta.", obj(text=1), add_note),
        Tool("read_notes", "Lee las últimas notas del usuario.", {"type": "object", "properties": {}}, read_notes),
        Tool("remember", "Guarda un dato estable del usuario (una frase corta).", obj(text=1), remember),
        Tool("forget", "Olvida los datos guardados que contengan este texto.", obj(text=1), forget),
    ]
