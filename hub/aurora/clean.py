"""Limpieza de lo que llega por la red, antes de que toque la base o a Claude."""
from datetime import datetime


def text(value):
    """Sin caracteres sueltos que no se pueden escribir (medio emoji cortado): tumbaban la respuesta entera."""
    if isinstance(value, str):
        return value.encode("utf-8", "replace").decode("utf-8")
    if isinstance(value, list):
        return [text(v) for v in value]
    if isinstance(value, dict):
        return {text(k): text(v) for k, v in value.items()}
    return value


def local_time(value: datetime) -> datetime:
    """El hub compara horas locales sin zona; una sola con zona rompía el orden de todas las notificaciones."""
    if value.tzinfo is None:
        return value
    try:
        return value.astimezone().replace(tzinfo=None)
    except (OverflowError, ValueError, OSError):   # extremos del calendario
        return value.replace(tzinfo=None)
