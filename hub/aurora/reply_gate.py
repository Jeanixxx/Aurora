import re
import time
from dataclasses import dataclass
from typing import Callable

# Una confirmación dictada puede venir como "Sí, envíalo" o "sí por favor"; solo cuenta si TODAS las palabras
# son de asentimiento o relleno. Cualquier otra cosa ("sí pero cámbialo") nunca envía.
_YES = {"sí", "si", "envíalo", "envialo", "mándalo", "mandalo", "claro", "ok", "okay", "dale", "adelante",
        "envía", "envia", "manda", "enviar", "mandar", "hazlo", "llama", "llámala", "llamala", "llámalo", "llamalo"}
_FILLER = {"por", "favor", "gracias", "aurora", "está", "esta", "bien", "perfecto", "y", "lo", "eso", "así", "asi"}
_NO = {"no", "cancela", "cancelar", "cancélalo", "cancelalo", "olvídalo", "olvidalo", "detente", "nunca"}


@dataclass
class Draft:
    """Algo que solo ocurre tras un sí explícito: un mensaje (chat, text) o una acción (run) como llamar."""
    chat: str
    text: str
    run: Callable[[], str] | None = None   # devuelve el id de la orden enviada al teléfono
    ok: str = "Enviado."
    fail: str = "No pude enviarlo"


class ReplyGate:
    def __init__(self, send: Callable[[str, str], None], clock: Callable[[], float] = time.monotonic, ttl: float = 300.0):
        self._send, self._clock, self._ttl = send, clock, ttl
        self._pending: Draft | None = None
        self._at = 0.0
        self.last_run_id: str | None = None   # orden de la última acción confirmada, para esperar su acuse
        self.last_ok, self.last_fail = "Enviado.", "No pude enviarlo"

    def draft(self, chat: str, text: str) -> str:
        self._pending, self._at = Draft(chat, text), self._clock()
        return f"Para {chat}: {text}. ¿La envío?"

    def propose(self, question: str, run: Callable[[], str], ok: str = "Hecho.", fail: str = "No pude hacerlo") -> str:
        """Deja una acción esperando el sí del usuario; el código, no el modelo, decide si se ejecuta."""
        self._pending, self._at = Draft("", question, run, ok, fail), self._clock()
        return question

    def pending(self) -> Draft | None:
        if self._pending is not None and self._clock() - self._at > self._ttl:
            self._pending = None  # un borrador viejo no debe interceptar lo que se diga horas después
        return self._pending

    @staticmethod
    def _kind(answer: str) -> str:
        words = re.sub(r"[^\wáéíóúüñ]+", " ", answer.lower()).split()
        if not words:
            return "other"
        if any(w in _NO for w in words):
            return "no"
        if any(w in _YES for w in words) and all(w in _YES or w in _FILLER for w in words):
            return "yes"
        return "other"

    def answer(self, text: str) -> str:
        """Consume el borrador pendiente. Devuelve "sent", "cancelled" (dijo que no) u "other" (habló de otra cosa)."""
        d, self._pending = self.pending(), None
        if d is None:
            return "other"
        kind = self._kind(text)
        if kind == "yes":
            self.last_ok, self.last_fail = d.ok, d.fail
            if d.run is not None:
                self.last_run_id = d.run()
            else:
                self.last_run_id = None
                self._send(d.chat, d.text)
            return "sent"
        return "cancelled" if kind == "no" else "other"

    def confirm(self, text: str) -> bool:
        return self.answer(text) == "sent"
