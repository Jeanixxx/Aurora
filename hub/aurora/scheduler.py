import calendar
import json
from datetime import datetime, timedelta
from functools import partial
from typing import Callable

from .store import Reminder, Store

RANG = "Sonó el recordatorio "
DONE = "Marcaste hecho el recordatorio "

STEPS = {"daily": timedelta(days=1), "weekdays": timedelta(days=1), "weekly": timedelta(weeks=1), "biweekly": timedelta(weeks=2)}


def next_due(due: datetime, repeat: str) -> datetime:
    """La siguiente vez que toca. «monthly:31» recuerda el día pedido: en febrero cae el 28 y en marzo vuelve al 31."""
    if repeat.startswith("monthly:"):
        year, month = (due.year + 1, 1) if due.month == 12 else (due.year, due.month + 1)
        return due.replace(year=year, month=month, day=min(int(repeat.split(":")[1]), calendar.monthrange(year, month)[1]))
    out = due + STEPS[repeat]
    while repeat == "weekdays" and out.weekday() >= 5:
        out += timedelta(days=1)
    return out


def _after(due: datetime, repeat: str, now: datetime) -> datetime:
    """Avanza hasta la primera vez posterior a [now]: lo perdido suena una vez, no todas juntas."""
    out = next_due(due, repeat)
    while out <= now:
        out = next_due(out, repeat)
    return out


class Scheduler:
    def __init__(self, store: Store, notify: Callable[[Reminder, Callable[[], None]], None],
                 now: Callable[[], datetime] = datetime.now):
        """notify(recordatorio, entregado): llama a entregado() cuando el teléfono de verdad lo tenga."""
        self._store = store
        self._notify = notify
        self._now = now
        self._sent: set[tuple[int, datetime]] = set()   # ya encolados en esta corrida; tras reiniciar se mandan otra vez

    def _first(self, due: datetime, repeat: str | None) -> datetime:
        """Un recordatorio que se repite empieza en su siguiente vez, no sonando de inmediato por una hora ya pasada."""
        if repeat is None:
            return due
        if repeat == "weekdays" and due.weekday() >= 5:
            due = next_due(due, repeat)
        return due if due >= self._now() else _after(due, repeat, self._now())

    def schedule(self, text: str, due: datetime, repeat: str | None = None) -> int:
        if repeat == "monthly":
            repeat = f"monthly:{due.day}"
        first, same = self._first(due, repeat), text.strip().casefold()
        for r in self._store.pending_reminders():   # pedirlo dos veces no debe hacer que suene dos veces
            if (r.text.strip().casefold(), r.due, r.repeat) == (same, first, repeat):
                return r.id
        return self._store.add_reminder(text, first, repeat)

    def edit(self, id: int, text: str | None = None, due: datetime | None = None, repeat: str | None = None) -> bool:
        """Cambia solo lo que se indique; repeat="none" deja de repetirlo."""
        r = self._store.reminder(id)
        if r is None:
            return False
        rule = r.repeat if repeat is None else None if repeat == "none" else repeat
        when = due or r.due
        if rule == "monthly" or (rule and rule.startswith("monthly:") and due):
            rule = f"monthly:{when.day}"
        self._store.update_reminder(id, text or r.text, self._first(when, rule), rule)
        return True

    def get(self, id: int) -> Reminder | None:
        return self._store.reminder(id)

    def delete(self, ids: list[int]) -> None:
        self._store.delete_reminders(ids)

    def tick(self, now: datetime) -> int:
        due = [r for r in self._store.due_reminders(now) if (r.id, r.due) not in self._sent]
        on_phone = self._on_phone()
        for r in due:
            self._sent.add((r.id, r.due))
            self._store.add_activity(f"{RANG}«{r.text}» (de las {r.due:%H:%M})", now)   # para «¿qué no hice hoy?»
            if (r.id, r.due.isoformat()) in on_phone:   # ya sonó allá con su propia alarma: no repetirlo
                self._delivered(r.id, r.due)
                continue
            try:
                self._notify(r, partial(self._delivered, r.id, r.due))
            except Exception:
                self._sent.discard((r.id, r.due))
                raise
        return len(due)

    def _delivered(self, id: int, due: datetime) -> None:
        r = self._store.reminder(id)
        if r is None or r.due != due:   # lo borraron o le cambiaron la hora mientras viajaba
            return
        try:
            following = None if r.repeat is None else _after(r.due, r.repeat, max(self._now(), r.due))
        except (OverflowError, ValueError):   # ya no hay siguiente en el calendario
            following = None
        if following is None:
            # sonó, pero eso no significa que se hizo: queda «vencido sin hacer» hasta que el usuario diga «hecho»
            self._store.mark_overdue(id)
        else:
            self._store.update_reminder(id, r.text, following, r.repeat)

    # ---- alarmas dentro del teléfono: suenan aunque la PC esté apagada

    def upcoming(self, now: datetime, days: int = 7, limit: int = 60) -> list[dict]:
        """Lo que el teléfono debe programar: cada vez que toca en los próximos [days] días."""
        end, out = now + timedelta(days=days), []
        for r in self._store.pending_reminders():
            due = r.due
            if due <= now:
                if r.repeat is None:
                    continue
                due = _after(due, r.repeat, now)
            while due <= end and len(out) < limit * 2:
                out.append({"id": r.id, "due": due.isoformat(), "text": r.text})
                if r.repeat is None:
                    break
                due = next_due(due, r.repeat)
        return sorted(out, key=lambda i: i["due"])[:limit]

    def _on_phone(self) -> set[tuple[int, str]]:
        try:
            return {(int(i), str(d)) for i, d in json.loads(self._store.setting("phone_alarms", "[]"))}
        except (ValueError, TypeError):
            return set()

    def phone_scheduled(self, items: list[tuple[int, str]]) -> None:
        """El teléfono informa qué alarmas tiene puestas. Las que ya llegaron a su hora se conservan hasta marcarlas."""
        now = self._now().isoformat()
        pending = {(r.id, r.due.isoformat()) for r in self._store.pending_reminders()}
        kept = {(i, d) for i, d in self._on_phone() if d <= now and (i, d) in pending}
        self._store.set_setting("phone_alarms", json.dumps(sorted(kept | {(int(i), d) for i, d in items})))

    def today(self, now: datetime) -> list[str]:
        """Los recordatorios que ya sonaron hoy, con «(marcado hecho)» si el usuario tocó «Hecho»."""
        since = now.replace(hour=0, minute=0, second=0, microsecond=0)
        rows = [t for t, _ in self._store.activity(since)]
        done = {t[len(DONE):] for t in rows if t.startswith(DONE)}
        out = []
        for t in rows:
            if t.startswith(RANG):
                what = t[len(RANG):]
                name = what.rsplit(" (de las", 1)[0]
                out.append(what + (" (marcado hecho)" if name in done else ""))
        return list(dict.fromkeys(out))

    def mark_done_today(self, text: str, now: datetime) -> None:
        """El botón «Hecho» de la notificación: queda en la bitácora y deja de estar vencido."""
        self._store.add_activity(f"{DONE}«{text.strip()[:200]}»", now)
        self._store.complete_overdue_text(text)

    def complete(self, id: int, now: datetime) -> str | None:
        """Marca hecho un recordatorio (vencido o pendiente de una sola vez). Uno que se repite no se apaga: se pasa a su siguiente vez."""
        r = self._store.reminder(id)
        if r is None:
            return None
        if r.repeat is not None and not r.overdue:
            try:
                self._store.update_reminder(id, r.text, _after(r.due, r.repeat, max(now, r.due)), r.repeat)
            except (OverflowError, ValueError):
                self._store.complete_reminder(id)
        else:
            self._store.complete_reminder(id)
        self._store.add_activity(f"{DONE}«{r.text.strip()[:200]}»", now)
        return r.text

    def overdue(self) -> list[Reminder]:
        return self._store.overdue_reminders()

    def pending(self) -> list[Reminder]:
        return self._store.pending_reminders()
