import logging
from dataclasses import dataclass
from datetime import datetime
from typing import Callable

from .calendar import Calendar
from .inbox import Inbox
from .learning import check_fact
from .reply_gate import ReplyGate
from .scheduler import Scheduler

REPEATS = {"daily": "cada día", "weekdays": "entre semana", "weekly": "cada semana", "biweekly": "cada 2 semanas",
           "monthly": "cada mes"}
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


def _first(lines: list[str], budget: int) -> str:
    """Las primeras líneas que caben (lo más próximo); avisa cuántas quedaron fuera."""
    kept, used = [], 0
    for line in lines:
        if kept and used + len(line) > budget:
            kept.append(f"(Hay {len(lines) - len(kept)} más que no caben aquí.)")
            break
        kept.append(line[:budget])
        used += len(line)
    return "\n".join(kept)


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


def build_tools(sched: Scheduler, inbox: Inbox, cal: Calendar, gate: ReplyGate,
                google_add: Callable[[str, str, str], str] | None = None) -> list[Tool]:
    """google_add: si Google está conectado, las citas van a Google Calendar (el calendario que comparte con Duet)."""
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

    def _bad_repeat(repeat: str) -> str:
        return f"No sé repetirlo «{repeat}». Opciones: {', '.join(REPEATS)}. No guardé nada."

    def set_reminder(text: str, due_iso: str, repeat: str = "") -> str:
        if repeat in ("", "none"):
            repeat = None
        elif repeat not in REPEATS:
            return _bad_repeat(repeat)
        if not text.strip():
            return "Falta de qué es el recordatorio. Pregúntale al usuario qué debe recordarle."
        sched.schedule(text, naive(due_iso), repeat)
        return f"Recordatorio creado{', se repite ' + REPEATS[repeat] if repeat else ''}."

    def edit_reminder(id: int, text: str = "", due_iso: str = "", repeat: str = "") -> str:
        if repeat and repeat != "none" and repeat not in REPEATS:
            return _bad_repeat(repeat)
        if not sched.edit(int(id), text.strip() or None, naive(due_iso) if due_iso else None, repeat or None):
            return f"No hay un recordatorio pendiente #{id}. Usa list_reminders para ver los números."
        return f"Cambiado: {_reminder(sched.get(int(id)))}"

    def delete_reminders(ids: list) -> str:
        found = [r for r in (sched.get(int(i)) for i in dict.fromkeys(ids)) if r is not None]
        if not found:
            return "No encontré esos recordatorios. Usa list_reminders para ver los números."
        what = f"el recordatorio «{found[0].text}»" if len(found) == 1 else \
            f"{len(found)} recordatorios ({', '.join(dict.fromkeys(r.text for r in found))[:200]})"
        # borrar no se deshace: solo se PROPONE y lo hace el sí del usuario
        q = gate.propose(f"¿Borro {what}?", lambda: sched.delete([r.id for r in found]),
                         ok="Listo, borrado.", fail="No pude borrarlo", verb="undo", local=True, screen="reminders")
        return f"NO borrado todavía. Pregúntale al usuario exactamente: {q}"

    def _reminder(r) -> str:
        every = f" (se repite {REPEATS[r.repeat.split(':')[0]]})" if r.repeat else ""
        return f"#{r.id} {r.due:%Y-%m-%d %H:%M} {r.text}{every}"

    def add_event(title: str, start_iso: str, end_iso: str) -> str:
        start, end = naive(start_iso), naive(end_iso)
        if google_add is not None:
            try:
                google_add(title, start.isoformat(timespec="minutes"), end.isoformat(timespec="minutes"))
                return "Cita agendada en Google Calendar (la ve también Duet)."
            except Exception:
                logging.warning("Google Calendar no respondió; la cita va al teléfono", exc_info=True)
                cal.add_event(title, start, end)
                return "Cita agendada en el calendario del teléfono: Google Calendar no respondió, así que Duet no la verá. Díselo al usuario."
        cal.add_event(title, start, end)
        return "Cita agendada."

    def draft_reply(chat: str, text: str) -> str:
        return f"BORRADOR NO enviado. {gate.draft(chat, text)}"

    def list_reminders() -> str:
        items, rang = sched.pending(), sched.today(datetime.now())
        out = _first(list(map(_reminder, items)), NOTIFICATIONS_BUDGET) if items else "No hay recordatorios pendientes."
        if rang:   # ya no están en la lista, pero son de hoy: sirven para «¿qué no hice hoy?»
            out += "\nYa sonaron hoy (ya no están pendientes):\n" + "\n".join(rang[-20:])
        return out

    return [
        Tool("list_reminders", "Lista los recordatorios pendientes y los que ya sonaron hoy (y si los marcó hechos).", {"type": "object", "properties": {}}, list_reminders),
        Tool("read_notifications",
             "Lee las notificaciones del teléfono: las pendientes (siguen en su barra, con todos los mensajes de cada chat). "
             "Con incluir_vistas también las que ya vio hoy, para «¿qué me escribieron hoy?» o «¿qué me dijo X?».",
             {"type": "object", "properties": {"incluir_vistas": {"type": "boolean"}}}, read_notifications),
        Tool("set_reminder", "Crea un recordatorio o alarma. due_iso en ISO 8601. repeat solo si el usuario pidió que se repita; "
             "para dos días distintos de la semana crea un recordatorio por cada uno.",
             {"type": "object", "properties": {"text": {"type": "string"}, "due_iso": {"type": "string"},
                                               "repeat": {"type": "string", "enum": list(REPEATS)}},
              "required": ["text", "due_iso"]}, set_reminder),
        Tool("edit_reminder", "Cambia un recordatorio por su número (de list_reminders): texto, hora o repetición. Manda solo lo que cambia; "
             "repeat=none deja de repetirlo.",
             {"type": "object", "properties": {"id": {"type": "integer"}, "text": {"type": "string"}, "due_iso": {"type": "string"},
                                               "repeat": {"type": "string", "enum": [*REPEATS, "none"]}},
              "required": ["id"]}, edit_reminder),
        Tool("delete_reminders", "Borra uno o varios recordatorios por sus números (de list_reminders), con una sola confirmación. "
             "Solo si el usuario lo pidió.",
             {"type": "object", "properties": {"ids": {"type": "array", "items": {"type": "integer"}}}, "required": ["ids"]},
             delete_reminders),
        Tool("add_event", "Agenda una cita. Fechas en ISO 8601.", obj(title=1, start_iso=1, end_iso=1), add_event),
        Tool("draft_reply", "Prepara un borrador; el usuario debe confirmar antes de enviarse.", obj(chat=1, text=1), draft_reply),
    ]


def _day(dia: str) -> str | None:
    """AAAA-MM-DD válido, o None."""
    try:
        return datetime.fromisoformat((dia or "").strip()[:10]).date().isoformat()
    except ValueError:
        return None


def task_tools(store, now: Callable[[], datetime] = datetime.now, gate: ReplyGate | None = None) -> list[Tool]:
    """Pendientes: cosas por hacer sin hora fija (con hora es un recordatorio; si es solo información, una nota)."""
    by_id = {"type": "object", "properties": {"id": {"type": "integer"}}, "required": ["id"]}

    def add_task(text: str, dia: str = "") -> str:
        if not text.strip():
            return "No entendí el pendiente; pregúntale cuál es."
        day = _day(dia)
        if dia and day is None:
            return "El día va como AAAA-MM-DD. No guardé nada."
        store.add_task(text.strip()[:300], day)
        return "Lo puse en tus pendientes" + (f" para el {day}." if day else ".")

    def list_tasks() -> str:
        days, today = store.task_days(), now().date().isoformat()
        def line(i: int, t: str) -> str:
            d = days.get(i)
            return f"#{i} {t}" + ("" if not d else " (para hoy)" if d == today else f" (para el {d})")
        return _first([line(i, t) for i, t in store.tasks()], NOTIFICATIONS_BUDGET) or "No hay pendientes."

    def complete_task(id: int) -> str:
        text = store.complete_task(int(id), now())
        return f"Hecho: {text}" if text else f"No hay un pendiente #{id}. Usa list_tasks para ver los números."

    def delete_task(ids: list) -> str:
        found = [(int(i), store.task(int(i))) for i in dict.fromkeys(ids)]
        found = [(i, t) for i, t in found if t]
        if not found:
            return "No encontré esos pendientes. Usa list_tasks para ver los números."
        if gate is None:
            return "No puedo borrar pendientes aquí."
        what = f"el pendiente «{found[0][1]}»" if len(found) == 1 else f"{len(found)} pendientes ({'; '.join(t for _, t in found)[:200]})"
        q = gate.propose(f"¿Borro {what}?", lambda: str(store.delete_tasks([i for i, _ in found])),
                         ok="Listo, borrado.", fail="No pude borrarlo", verb="undo", local=True, screen="tasks")
        return f"NO borrado todavía. Pregúntale al usuario exactamente: {q}"

    tools = [
        Tool("add_task", "Agrega un pendiente: algo que el usuario tiene que hacer y no tiene hora. dia (AAAA-MM-DD) solo si dijo para qué día.",
             {"type": "object", "properties": {"text": {"type": "string"}, "dia": {"type": "string"}}, "required": ["text"]}, add_task),
        Tool("list_tasks", "Lista los pendientes sin hacer, con su número y, si tienen, su día.", {"type": "object", "properties": {}}, list_tasks),
        Tool("complete_task", "Marca como hecho un pendiente por su número (de list_tasks): «ya lo hice», «tacha», «palomea».", by_id, complete_task),
    ]
    if gate is not None:
        tools.append(Tool("delete_task", "Borra uno o varios pendientes por sus números (de list_tasks), con una sola confirmación: "
                          "«quita», «borra», «elimina». Solo si el usuario lo pidió.",
                          {"type": "object", "properties": {"ids": {"type": "array", "items": {"type": "integer"}}}, "required": ["ids"]},
                          delete_task))
    return tools


def memory_tools(store, gate: ReplyGate | None = None) -> list[Tool]:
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

    def offers(activar: bool) -> str:
        for key in ("proactive_offers", "bank_offers"):
            store.set_setting(key, "1" if activar else "0")
        return "Listo: volveré a ofrecerte cosas por tus notificaciones." if activar else "Listo: ya no te ofreceré nada por tus notificaciones."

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

    def read_notes(buscar: str = "") -> str:
        notes = store.notes(find=buscar)
        return "\n".join(_newest(notes, NOTIFICATIONS_BUDGET)) if notes else "No hay notas con eso." if buscar else "No tienes notas."

    def delete_note(buscar: str) -> str:
        found = store.find_notes(buscar) if len((buscar or "").strip()) >= 3 else []
        if not found:
            return "No encontré una nota con eso. Usa read_notes para ver cómo está escrita."
        if len(found) > 3:
            return f"Hay {len(found)} notas con «{buscar}»: pídele al usuario algo más preciso."
        if gate is None:
            return "No puedo borrar notas aquí."
        what = f"la nota «{found[0][1][:150]}»" if len(found) == 1 else f"{len(found)} notas ({'; '.join(t[:60] for _, t in found)})"
        q = gate.propose(f"¿Borro {what}?", lambda: str(store.delete_notes([i for i, _ in found])),
                         ok="Listo, borrada.", fail="No pude borrarla", verb="undo", local=True, screen="notes")
        return f"NO borrada todavía. Pregúntale al usuario exactamente: {q}"

    extra = [Tool("delete_note", "Borra una nota (o hasta tres) que contenga este texto, con confirmación. Solo si el usuario lo pidió.",
                  obj(buscar=1), delete_note)] if gate is not None else []
    return extra + [
        Tool("add_note", "Anota una idea o un dato suelto que el usuario dicta. Si es algo por hacer usa add_task; si tiene hora, set_reminder. Cambia «ayer» u «hoy» por la fecha real en el texto.", obj(text=1), add_note),
        Tool("read_notes", "Lee las notas del usuario, con su fecha; es su bitácora de trabajo y vida. Usa buscar para encontrar a qué se refiere algo.",
             {"type": "object", "properties": {"buscar": {"type": "string"}}}, read_notes),
        Tool("remember", "Guarda un dato estable del usuario (una frase corta).", obj(text=1), remember),
        Tool("forget", "Olvida los datos y hábitos guardados que contengan este texto.", obj(text=1), forget),
        Tool("what_i_know", "Dice qué sabes del usuario (datos guardados y hábitos aprendidos). Úsala si pregunta qué sabes de él.", {"type": "object", "properties": {}}, what_i_know),
        Tool("avisos_proactivos", "Enciende o apaga las ofertas que haces por las notificaciones (cargos del banco, entregas, rendimiento, trabajo). "
             "Úsala solo si el usuario pide que dejes de (o vuelvas a) ofrecer cosas por sus notificaciones.",
             {"type": "object", "properties": {"activar": {"type": "boolean"}}, "required": ["activar"]}, offers),
    ]
