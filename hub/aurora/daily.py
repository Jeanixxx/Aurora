"""Resumen de la mañana: a la hora que pidió el usuario, Aurora lo arma y lo manda al teléfono."""
import re
from datetime import datetime, timedelta
from typing import Callable

from .tools import Tool, obj

LATE = timedelta(hours=3)   # si la PC estuvo apagada y ya pasó mucho, ese día se salta


class DailySummary:
    def __init__(self, store, brief: Callable[[], str], send: Callable[[str], None],
                 now: Callable[[], datetime] = datetime.now):
        self._store, self._brief, self._send, self._now = store, brief, send, now

    def set_time(self, hour: int | None, minute: int = 0) -> None:
        now = self._now()
        if hour is None:
            self._store.set_setting("brief_at", "")
            return
        self._store.set_setting("brief_at", f"{hour:02d}:{minute:02d}")
        passed = (now.hour, now.minute) >= (hour, minute)   # la hora de hoy ya pasó: empieza mañana
        self._store.set_setting("brief_last", now.date().isoformat() if passed else "")

    def tick(self) -> bool:
        at, now = self._store.setting("brief_at"), self._now()
        if not at or self._store.setting("brief_last") == now.date().isoformat():
            return False
        hour, minute = map(int, at.split(":"))
        target = now.replace(hour=hour, minute=minute, second=0, microsecond=0)
        if not target <= now <= target + LATE:
            return False
        self._store.set_setting("brief_last", now.date().isoformat())
        self._send(self._brief())
        return True


def daily_tools(daily: DailySummary) -> list[Tool]:
    def set_daily_summary(hora: str) -> str:
        t = (hora or "").strip().lower()
        if t in ("", "no", "off", "ninguna"):
            daily.set_time(None)
            return "Quité el resumen diario."
        m = re.fullmatch(r"(\d{1,2}):(\d{2})", t)
        if not m or int(m[1]) > 23 or int(m[2]) > 59:
            return "Dame la hora en formato HH:MM de 24 horas, por ejemplo 07:30."
        daily.set_time(int(m[1]), int(m[2]))
        return f"Listo, te mando el resumen todos los días a las {int(m[1]):02d}:{m[2]}."

    return [Tool("set_daily_summary", "Programa (hora HH:MM de 24 horas) o quita (hora=no) el resumen automático de cada día.",
                 obj(hora=1), set_daily_summary)]
