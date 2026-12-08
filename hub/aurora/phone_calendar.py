from datetime import datetime

from .calendar import _check
from .outbox import Outbox


class PhoneCalendar:
    """Agenda citas en el calendario del teléfono (que ya se sincroniza con Google). Solo afirma que
    la cita existe cuando el teléfono lo confirma."""

    def __init__(self, outbox: Outbox, timeout: float = 12.0):
        self._outbox, self._timeout = outbox, timeout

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
