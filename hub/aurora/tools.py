from dataclasses import dataclass
from datetime import datetime
from typing import Callable

from .calendar import Calendar
from .inbox import Inbox
from .learning import check_fact
from .reply_gate import ReplyGate
from .scheduler import Scheduler

NOTIFICATIONS_BUDGET = 12_000   # caracteres: 200 chats largos inflarían cada petición a Claude (costo y lentitud)


def _newest(lines: list[str], budget: int) -> list[str]:
    """Las líneas más recientes que caben, en su orden; avisa cuántas quedaron fuera."""
    kept, used = [], 0
    for line in reversed(lines):
        if kept and used + len(line) > budget:
            break
        kept.append(line[:budget])
        used += len(line)
    left = len(lines) - len(kept)
    note = [f"(Hay {left} más antiguas que no caben aquí.)"] if left else []
    return note + kept[::-1]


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
    def _line(n) -> str:
        # con día y hora: el resumen del trayecto solo debe contar lo de hoy, no mensajes de hace días
        return f"[{n.app} {n.ts:%d/%m %H:%M}] {n.chat or ''}: {n.text if n.text is not None else '(texto oculto)'}"

    def read_notifications(incluir_vistas: bool = False) -> str:
        """Lo pendiente es lo que sigue en la barra del teléfono; lo visto hoy solo si se pide."""
        items, seen = inbox.unread(), inbox.seen_today()
        out = ["Pendientes (siguen en la barra del teléfono):", *_newest([_line(n) for n in items], NOTIFICATIONS_BUDGET)] if items else ["Sin notificaciones pendientes."]
        if incluir_vistas:
            out += ["Ya vistas hoy (el usuario ya las abrió o quitó):", *_newest([_line(n) for n in seen], NOTIFICATIONS_BUDGET // 2)] if seen else ["Ninguna vista hoy."]
        elif seen:
            out.append(f"(Hoy ya vio otras {len(seen)}; léelas con incluir_vistas solo si pregunta por lo de hoy o lo que ya vio.)")
        return "\n".join(out)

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
        Tool("read_notifications",
             "Lee las notificaciones del teléfono: las pendientes (siguen en su barra, con todos los mensajes de cada chat). "
             "Con incluir_vistas también las que ya vio hoy, para «¿qué me escribieron hoy?» o «¿qué me dijo X?».",
             {"type": "object", "properties": {"incluir_vistas": {"type": "boolean"}}}, read_notifications),
        Tool("set_reminder", "Crea un recordatorio o alarma. due_iso en ISO 8601.", obj(text=1, due_iso=1), set_reminder),
        Tool("add_event", "Agenda una cita. Fechas en ISO 8601.", obj(title=1, start_iso=1, end_iso=1), add_event),
        Tool("draft_reply", "Prepara un borrador; el usuario debe confirmar antes de enviarse.", obj(chat=1, text=1), draft_reply),
    ]


def memory_tools(store) -> list[Tool]:
    def remember(text: str) -> str:
        why = check_fact(text)
        if why:
            return f"No guardo eso: {why}."
        store.add_memory(text)
        return "Guardé eso."

    def forget(text: str) -> str:
        if len(text.strip()) < 3:
            return "Eso es demasiado corto y borraría de más. Pregúntale al usuario qué quiere que olvides."
        n = store.forget_memory(text) + store.forget_habit_fragment(text)
        return "Olvidé eso." if n else "No encontré nada parecido para olvidar."

    def what_i_know() -> str:
        facts = [m["text"] for m in store.memory_items()]
        learned = [h["label"] for h in store.habits()]
        if not facts and not learned:
            return "Todavía no sé nada tuyo: no me has pedido recordar nada ni he aprendido hábitos."
        out = []
        if facts:
            out.append("Datos que guardé: " + "; ".join(facts) + ".")
        if learned:
            out.append("Cosas que aprendí al usarme (cómo les dices a tus contactos): " + "; ".join(learned) + ".")
        return " ".join(out)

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
        Tool("forget", "Olvida los datos y hábitos guardados que contengan este texto.", obj(text=1), forget),
        Tool("what_i_know", "Dice qué sabes del usuario (datos guardados y hábitos aprendidos). Úsala si pregunta qué sabes de él.", {"type": "object", "properties": {}}, what_i_know),
    ]
