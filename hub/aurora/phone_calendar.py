import json
from datetime import datetime, timedelta

from .calendar import _check
from .outbox import Outbox


class PhoneCalendar:
    """Agenda citas en el calendario del teléfono (que ya se sincroniza con Google). Solo afirma que
    la cita existe cuando el teléfono lo confirma."""

    def __init__(self, outbox: Outbox, timeout: float = 12.0):
        self._outbox, self._timeout = outbox, timeout

    def busy(self, now: datetime) -> bool | None:
        """0.34: ¿está en una cita ahora, o empieza en 10 minutos? None si el teléfono no contestó. Sin permiso de calendario no hay
        forma de saberlo: cuenta como que no. El teléfono no dice cuánto dura cada una: se supone una hora."""
        res = self._outbox.wait(self._outbox.push({"type": "agenda", "days": 1}), self._timeout)
        if res is None:
            return None
        try:
            events = json.loads(res[1]) if res[0] else []
            starts = [(datetime.fromisoformat(e["start"]), int(e.get("dur") or 60)) for e in events if not e.get("all_day")]
        except (ValueError, KeyError, TypeError):
            return False
        return any(at - timedelta(minutes=10) <= now < at + timedelta(minutes=dur) for at, dur in starts)

    def add_event(self, title: str, start: datetime, end: datetime) -> str:
        _check(start, end)
        cid = self._outbox.push({"type": "event", "title": title, "start": start.isoformat(), "end": end.isoformat()})
        res = self._outbox.wait(cid, self._timeout)
        if res is None:
            raise RuntimeError("el teléfono no confirmó la cita; dile al usuario que no puedes asegurar que se creó")
        ok, detail = res
        if not ok:
            raise RuntimeError(f"no se pudo crear la cita: {detail}")
        return cid
