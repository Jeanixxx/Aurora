import re
import time
from dataclasses import dataclass
from typing import Callable, Union

# texto fijo, o una función que arma el texto con el detalle que confirmó el teléfono (p. ej. el saldo que dio Ábaco)
Say = Union[str, Callable[[str], str]]


def say(msg: "Say", detail: str) -> str:
    return msg(detail) if callable(msg) else msg

# Una confirmación dictada puede venir como "Sí, envíalo" o "sí por favor"; solo cuenta si TODAS las palabras
# son de asentimiento o relleno. Cualquier otra cosa ("sí pero cámbialo") nunca envía.
_SEND = {"envíalo", "envialo", "mándalo", "mandalo", "envía", "envia", "manda", "enviar", "mandar", "envíala", "enviala", "mándala", "mandala"}
_CALL = {"llama", "llámala", "llamala", "llámalo", "llamalo", "llamar", "márcale", "marcale"}
_NOTE = {"anótalo", "anotalo", "anota", "anótala", "anotala", "regístralo", "registralo", "registra", "apúntalo", "apuntalo",
         "apunta", "guárdalo", "guardalo",
         "regístrate", "registrate", "anótame", "anotame", "apúntame", "apuntame"}
_UNDO = {"quítalo", "quitalo", "quita", "bórralo", "borralo", "borra", "deshazlo", "deshaz", "elimínalo", "eliminalo",
         "quítalos", "quitalos", "bórralos", "borralos", "elimínalos", "eliminalos", "elimina", "eliminar", "borrar", "quitar",
         "quítala", "quitala", "bórrala", "borrala", "elimínala", "eliminala", "quítalas", "quitalas", "bórralas", "borralas",
         "elimínalas", "eliminalas", "tacha", "táchalo", "tachalo", "táchala", "tachala", "táchalos", "tachalos"}
_ACTIONS = _SEND | _CALL | _NOTE | _UNDO
# cada acción solo se confirma con SUS verbos: «llámala» ante «¿La envío?» no envía el mensaje (pide otra cosa)
_VERBS = {"send": _SEND, "call": _CALL, "note": _NOTE, "undo": _UNDO, "": set()}
_YES = _ACTIONS | {"sí", "si", "claro", "ok", "okay", "dale", "adelante", "hazlo",
        "correcto", "exacto", "afirmativo", "vale", "va", "sale", "órale", "orale", "simón", "simon", "procede", "supuesto",
        "quiero", "ándale", "andale"}
_FILLER = {"por", "favor", "gracias", "aurora", "está", "esta", "bien", "perfecto", "y", "lo", "eso", "así", "asi",
           "es", "pues", "ya", "desde", "luego", "que", "tal", "cual"}
UNCLEAR_MAX_WORDS = 2   # una respuesta así de corta que no es sí ni no suele ser un error de reconocimiento de voz
_QUESTION = {"qué", "que", "quién", "quien", "cuál", "cual", "cómo", "como", "cuándo", "cuando", "dónde", "donde", "cuánto", "cuanto"}
_YES_PHRASES = {"así es", "asi es", "eso es", "eso mismo", "así mismo", "asi mismo"}
_NO = {"no", "nel", "nop", "nope", "negativo", "cancela", "cancelar", "cancélalo", "cancelalo", "olvídalo", "olvidalo", "detente", "nunca"}
# palabras que convierten un «sí …» en un cambio: «sí, pero a las 5», «sí, mejor mañana»
_BUT = {"pero", "mejor", "cambia", "cámbialo", "cambialo", "cámbiale", "cambiale", "cambiar", "espera", "aunque", "modifica",
        "corrige", "agrega", "añade", "agrégale", "agregale", "añádele", "anadele", "solo", "sólo", "excepto", "menos", "vez"}
# las acciones que se quedan en casa (anotar, guardar, borrar lo propio) aceptan un «sí» con palabras de más
# («sí gordo», «sí elimina el de Mariano»); enviar y llamar llegan a otra persona y siguen siendo estrictas
_LENIENT = {"note", "undo", ""}


@dataclass
class Draft:
    """Algo que solo ocurre tras un sí explícito: un mensaje (chat, text) o una acción (run) como llamar."""
    chat: str
    text: str
    run: Callable[[], str] | None = None   # devuelve el id de la orden enviada al teléfono
    ok: Say = "Enviado."
    fail: Say = "No pude enviarlo"
    learn: Callable[[str], None] | None = None   # se llama con el detalle del acuse cuando el teléfono confirma que sí ocurrió
    reasked: bool = False   # ya se le pidió aclarar una vez: la segunda respuesta confusa descarta el borrador
    verb: str = "send"   # "send" (mensaje), "call" (llamada), "note"/"undo" (Ábaco) o "" (otra acción): qué verbos cuentan como sí
    wait: float = 0.0    # cuánto esperar el acuse, si la acción tarda más que lo normal (0 = lo normal)
    local: bool = False  # se hace dentro del hub: no hay acuse del teléfono que esperar
    screen: str = ""     # ventana de la app que conviene enseñar cuando se haga (ver screens.py)


class ReplyGate:
    def __init__(self, send: Callable[[str, str], None], clock: Callable[[], float] = time.monotonic, ttl: float = 300.0):
        self._send, self._clock, self._ttl = send, clock, ttl
        self._pending: Draft | None = None
        self._at = 0.0
        self.last_run_id: str | None = None   # orden de la última acción confirmada, para esperar su acuse
        self.last_ok, self.last_fail = "Enviado.", "No pude enviarlo"   # str o función(detalle) → str (ver say)
        self.last_wait = 0.0
        self.last_local = False
        self.last_screen = ""
        self.last_learn: Callable[[str], None] | None = None

    def _free(self) -> None:
        d = self.pending()
        if d is not None:   # dos preguntas en un turno: un «sí» solo podría responder a una, así que la segunda no se prepara
            raise ValueError(f"ya hay otra acción esperando el sí del usuario ({self.reprompt()}). "
                             "Pregunta solo por esa; esta NO quedó preparada.")

    def draft(self, chat: str, text: str) -> str:
        self._free()
        self._pending, self._at = Draft(chat, text), self._clock()
        return f"Para {chat}: {text}. ¿La envío?"

    def propose(self, question: str, run: Callable[[], str], ok: Say = "Hecho.", fail: Say = "No pude hacerlo",
                learn: Callable[[str], None] | None = None, verb: str = "", wait: float = 0.0, local: bool = False,
                screen: str = "") -> str:
        """Deja una acción esperando el sí del usuario; el código, no el modelo, decide si se ejecuta."""
        self._free()
        self._pending, self._at = Draft("", question, run, ok, fail, learn, verb=verb, wait=wait, local=local, screen=screen), self._clock()
        return question

    def pending(self) -> Draft | None:
        if self._pending is not None and self._clock() - self._at > self._ttl:
            self._pending = None  # un borrador viejo no debe interceptar lo que se diga horas después
        return self._pending

    def reprompt(self) -> str:
        """La pregunta pendiente, para repetirla tal cual."""
        d = self._pending
        return "" if d is None else (d.text if d.run is not None else f"Para {d.chat}: {d.text}. ¿La envío?")

    @staticmethod
    def _kind(answer: str, verb: str = "send") -> str:
        words = re.sub(r"[^\wáéíóúüñ]+", " ", answer.lower()).split()
        if not words:
            return "other"
        if any(w in _NO for w in words):
            # «no, son 2200» o «no, mejor dile que…» traen algo nuevo: no se ejecuta nada, pero se atiende lo que dijo
            rest = [w for w in words if w not in _NO and w not in _FILLER]
            corrects = any(w.isdigit() for w in rest) or ("mejor" in rest and len(rest) > 1)
            return "other" if corrects else "no"
        if "?" in answer or any(w in _ACTIONS - _VERBS.get(verb, set()) for w in words):
            return "other"   # «¿sí?» es una duda, y otro verbo pide otra acción
        if " ".join(words) in _YES_PHRASES:
            return "yes"
        if any(w in _YES for w in words) and all(w in _YES or w in _FILLER for w in words):
            return "yes"
        own = _VERBS.get(verb, set())
        if verb in _LENIENT and (words[0] in _YES - _ACTIONS or words[0] in own) \
                and not any(w in _BUT or w.isdigit() for w in words):
            return "yes"
        return "other"

    def answer(self, text: str) -> str:
        """Consume el borrador pendiente. Devuelve "sent", "cancelled" (dijo que no), "unclear" (respuesta corta y confusa: se repite la pregunta) u "other" (habló de otra cosa)."""
        d = self.pending()
        if d is None:
            return "other"
        kind = self._kind(text, d.verb)
        if kind == "other" and not d.reasked and "?" not in text and 0 < len(text.split()) <= UNCLEAR_MAX_WORDS \
                and not any(w in _QUESTION for w in re.sub(r"[^\wáéíóúüñ]+", " ", text.lower()).split()):
            d.reasked = True
            return "unclear"   # el borrador sigue pendiente: el api vuelve a preguntar en vez de adivinar
        self._pending = None
        if kind == "yes":
            self.last_ok, self.last_fail, self.last_wait = d.ok, d.fail, d.wait
            self.last_learn = d.learn
            self.last_local = d.local
            self.last_screen = d.screen
            if d.run is not None:
                self.last_run_id = d.run()
            else:
                self.last_run_id = None
                self._send(d.chat, d.text)
            return "sent"
        return "cancelled" if kind == "no" else "other"
