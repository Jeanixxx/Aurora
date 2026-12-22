"""Fechas dichas como las dice una persona (0.27): «lunes 22 de diciembre a las 9:00».

Aurora repite lo que quedó guardado con el día de la semana, y el código (no el modelo) frena dos errores que se vieron en
el uso real: una hora que ya pasó (sonaría de golpe) y «mañana» dicho de madrugada (¿hoy después de dormir, o pasado?).
"""
import re
from datetime import date, datetime, timedelta

DIAS = ("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
MESES = ("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")
MADRUGADA_HASTA = 5   # de 0:00 a 4:59 «mañana» es ambiguo para quien no ha dormido


def fecha(d: date) -> str:
    """«lunes 22 de diciembre»."""
    return f"{DIAS[d.weekday()]} {d.day} de {MESES[d.month - 1]}"


def momento(dt: datetime) -> str:
    """«lunes 22 de diciembre a las 9:00»."""
    return f"{fecha(dt.date())} a las {dt.hour}:{dt.minute:02d}"


def reloj(now: datetime, zona: str) -> str:
    """La línea de contexto de cada turno: qué día es hoy y mañana con su nombre, y el aviso de madrugada."""
    today, tomorrow = now.date(), now.date() + timedelta(days=1)
    line = (f"hoy es {fecha(today)} de {today.year} y son las {now.hour}:{now.minute:02d} (zona {zona}); "
            f"mañana es {fecha(tomorrow)}.")
    if now.hour < MADRUGADA_HASTA:
        line += (f" Es de madrugada: si el usuario dice «mañana» casi siempre quiere decir hoy {fecha(today)} (después de dormir); "
                 f"úsalo así y dilo, sin preguntar (si dice el {fecha(tomorrow)}, es ese).")
    return line


def ya_paso(when: datetime, now: datetime) -> bool:
    """Una hora de una sola vez que ya pasó (con un minuto de gracia)."""
    return when < now - timedelta(minutes=1)


def manana_dudoso(day: date, heard: str, now: datetime) -> bool:
    """De madrugada, «mañana» puede ser hoy (tras dormir) o el día siguiente: True si eligió el siguiente sin decir cuál."""
    if now.hour >= MADRUGADA_HASTA or day != now.date() + timedelta(days=1):
        return False
    return bool(_MANANA.search(heard or ""))


# «mañana» como día, no «pasado mañana» ni «de/en/por la mañana»
_MANANA = re.compile(r"(?<!pasado )(?<!la )\bmañana\b", re.IGNORECASE)
