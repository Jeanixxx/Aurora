from dataclasses import dataclass
from typing import Callable

_YES = {"sí", "si", "sí envíalo", "si envíalo", "envíalo", "envialo", "claro", "ok", "dale", "adelante"}


@dataclass
class Draft:
    chat: str
    text: str


class ReplyGate:
    def __init__(self, send: Callable[[str, str], None]):
        self._send = send
        self._pending: Draft | None = None

    def draft(self, chat: str, text: str) -> str:
        self._pending = Draft(chat, text)
        return f"Para {chat}: {text}. ¿La envío?"

    def pending(self) -> Draft | None:
        return self._pending

    def confirm(self, answer: str) -> bool:
        d, self._pending = self._pending, None
        if d is None or answer.strip().lower().strip(".,!¡") not in _YES:
            return False
        self._send(d.chat, d.text)
        return True
