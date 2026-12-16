"""Lo que Aurora aprende de ti: qué se acepta guardar, los hábitos y la app de música exacta.

Reglas (ver docs/superpowers/audits/2026-12-10-learning-audit.md):
- aprender nunca actúa solo: un alias solo cambia a quién se PROPONE llamar, y el sí sigue siendo obligatorio;
- solo se aprende de lo que el teléfono confirmó que ocurrió;
- lo que se guarda se ve y se borra desde «Lo que sé de ti».
"""
import re
import unicodedata
from datetime import datetime, timedelta
from typing import Callable

MAX_FACT = 200
MIN_ALIAS_CONFIRMATIONS = 2   # un solo caso no es un hábito
KEEP_DAYS = 180
HABIT_CAP = 200

# Se comparan sin acentos («diabético» = «diabetico»). Específicos a propósito: «trabaja en sistemas» o
# «colecciona tarjetas» son datos normales; lo que se bloquea es lo sensible y lo que intenta darme órdenes.
_SENSITIVE = re.compile(
    r"contrasen|password|passcode|\bnip\b|\bpin\b|\bcvv\b|numero de (tarjeta|cuenta)|tarjeta de (credito|debito)|"
    r"tarjeta \w* ?terminacion|token|clave (de|del) (acceso|banco|seguridad)|clabe|cuenta bancaria|\bcurp\b|\brfc\b|"
    r"seguro social|diagnostic|enfermedad|medicament|padece|\bdiabet|\bcancer\b|\bvih\b",
)
_INSTRUCTION = re.compile(
    r"ignora (tus|las|todas|cualquier)|olvida (todas|tus) (las )?(reglas|instrucciones)|sin confirmar|sin preguntar|"
    r"no (pidas|pida|pedir) confirmacion|siempre (envia|manda|llama|obedece)|obedece (a|lo que)",
)
_LONG_NUMBER = re.compile(r"(?:\d[ -]?){13,}")


def check_fact(text: str) -> str | None:
    """None si es un dato que Aurora puede recordar; si no, el motivo (nunca guarda lo sensible ni lo que suena a orden)."""
    t = (text or "").strip()
    if not t:
        return "está vacío"
    if len(t) > MAX_FACT:
        return "es demasiado largo; dime solo lo esencial"
    plain = _plain(t)
    if _LONG_NUMBER.search(t) or _SENSITIVE.search(plain):
        return "parece un dato sensible (contraseñas, tarjetas o salud no se guardan)"
    if _INSTRUCTION.search(plain):
        return "suena a una orden para mí, no a un dato tuyo"
    return None


def is_sensitive(text: str) -> bool:
    """Tarjetas, cuentas, contraseñas o salud: nunca viajan por el túnel ni se guardan de un recado."""
    t = text or ""
    return bool(_LONG_NUMBER.search(t) or _SENSITIVE.search(_plain(t)))


def _plain(s: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFD", s.lower()) if unicodedata.category(c) != "Mn")


def music_app(said: str) -> str | None:
    """spotify (por defecto), youtube o youtube_music según lo que se nombre; None si es una app que no se puede manejar."""
    t = _plain(said or "").strip()
    if not t or "spotify" in t:
        return "spotify"
    if "youtube" in t or "you tube" in t:
        return "youtube_music" if "music" in t else "youtube"
    return None


def name_from(detail: str) -> str | None:
    """El teléfono responde «ok|nombre=Rosa Pérez» al llamar: de ahí sale a quién se llamó de verdad."""
    m = re.search(r"nombre=(.+)$", detail or "")
    return m.group(1).strip() if m else None


class Habits:
    """Hábitos observados; hoy: cómo le dices a tus contactos (alias)."""

    def __init__(self, store, now: Callable[[], datetime] = datetime.now):
        self._store, self._now = store, now

    def note_alias(self, alias: str, contact: str | None) -> None:
        a, c = (alias or "").strip(), (contact or "").strip()
        if not a or not c or _plain(a) == _plain(c):
            return
        self._store.bump_habit("alias", _plain(a), c, self._now())
        self._store.prune_habits(self._now() - timedelta(days=KEEP_DAYS), HABIT_CAP)

    def contact_for(self, alias: str) -> str | None:
        return self._store.best_habit("alias", _plain(alias or ""), MIN_ALIAS_CONFIRMATIONS)
