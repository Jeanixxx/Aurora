import os
from datetime import datetime
from typing import Protocol


def _check(start: datetime, end: datetime) -> None:
    if end <= start:
        raise ValueError("el fin de la cita debe ser posterior al inicio")


class Calendar(Protocol):
    def add_event(self, title: str, start: datetime, end: datetime) -> str: ...


class FakeCalendar:
    def __init__(self):
        self.events: list[tuple[str, datetime, datetime]] = []

    def add_event(self, title: str, start: datetime, end: datetime) -> str:
        _check(start, end)
        self.events.append((title, start, end))
        return f"fake-{len(self.events)}"


class GoogleCalendar:
    """Implementación real pendiente de credenciales (GOOGLE_CALENDAR_TOKEN)."""

    def add_event(self, title: str, start: datetime, end: datetime) -> str:
        _check(start, end)
        if not os.environ.get("GOOGLE_CALENDAR_TOKEN"):
            raise RuntimeError("Google Calendar aún no está conectado; dile al usuario que todavía no puedes agendar citas")
        raise RuntimeError("Google Calendar aún no está conectado; dile al usuario que todavía no puedes agendar citas")
