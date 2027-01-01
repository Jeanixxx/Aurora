import re
import time
import unicodedata
from dataclasses import dataclass
from typing import Callable, Union

from .similar import _raiz

# texto fijo, o una función que arma el texto con el detalle que confirmó el teléfono (p. ej. el saldo que dio Ábaco)
Say = Union[str, Callable[[str], str]]


def say(msg: "Say", detail: str) -> str:
    return msg(detail) if callable(msg) else msg

# Una confirmación dictada puede venir como "Sí, envíalo" o "sí por favor"; solo cuenta si TODAS las palabras
# son de asentimiento o relleno. Cualquier otra cosa ("sí pero cámbialo") nunca envía.
_SEND = {"envíalo", "envialo", "mándalo", "mandalo", "envía", "envia", "manda", "enviar", "mandar", "envíala", "enviala", "mándala", "mandala"}
_CALL = {"llama", "llámala", "llamala", "llámalo", "llamalo", "llamar", "márcale", "marcale"}
_NOTE = {"anótalo", "anotalo", "anota", "anótala", "anotala", "regístralo", "registralo", "registra", "apúntalo", "apuntalo",
         "apunta", "guárdalo", "guardalo", "márcalo", "marcalo", "márcala", "marcala", "pásalo", "pasalo", "ponlo", "ponla", "agrégalo", "agregalo",
         "agrégala", "agregala",
         "regístrate", "registrate", "anótame", "anotame", "apúntame", "apuntame"}
_UNDO = {"quítalo", "quitalo", "quita", "bórralo", "borralo", "borra", "deshazlo", "deshaz", "elimínalo", "eliminalo",
         "quítalos", "quitalos", "bórralos", "borralos", "elimínalos", "eliminalos", "elimina", "eliminar", "borrar", "quitar",
         "quítala", "quitala", "bórrala", "borrala", "elimínala", "eliminala", "quítalas", "quitalas", "bórralas", "borralas",
         "elimínalas", "eliminalas"}   # 0.27: «tacha» es marcar hecho, nunca el sí de un borrado
_ACTIONS = _SEND | _CALL | _NOTE | _UNDO
# cada acción solo se confirma con SUS verbos: «llámala» ante «¿La envío?» no envía el mensaje (pide otra cosa)
_VERBS = {"send": _SEND, "call": _CALL, "note": _NOTE, "undo": _UNDO, "": set()}
_YES = _ACTIONS | {"sí", "si", "claro", "ok", "okay", "dale", "adelante", "hazlo",
        "correcto", "exacto", "afirmativo", "vale", "va", "sale", "órale", "orale", "simón", "simon", "procede", "supuesto",
        "quiero", "ándale", "andale",
        "confirmo", "confirma", "confirmado", "acepto", "aceptado", "okey", "oki", "okis", "sip", "yes"}
_FILLER = {"por", "favor", "gracias", "aurora", "está", "esta", "bien", "perfecto", "y", "lo", "eso", "así", "asi",
           "es", "pues", "ya", "desde", "luego", "que", "tal", "cual", "te", "dije", "digo"}   # «ya te dije que sí»
UNCLEAR_MAX_WORDS = 2   # una respuesta así de corta que no es sí ni no suele ser un error de reconocimiento de voz
_QUESTION = {"qué", "que", "quién", "quien", "cuál", "cual", "cómo", "como", "cuándo", "cuando", "dónde", "donde", "cuánto", "cuanto"}
_YES_PHRASES = {"así es", "asi es", "eso es", "eso mismo", "así mismo", "asi mismo", "de acuerdo"}
# 0.32.1: al anotar algo propio también valen los síes de confianza; enviar o llamar sigue pidiendo uno claro
_SOFT = {"bueno", "listo", "perfecto", "así", "asi", "eso", "bien", "ajá", "aja", "ajam", "mjm"}
_NO_PHRASES = {"qué va", "que va"}   # 0.34: «¡qué va!» es un no, aunque lleve «va»
_NO = {"no", "nel", "nop", "nope", "negativo", "cancela", "cancelar", "cancélalo", "cancelalo", "olvídalo", "olvidalo", "detente", "nunca"}
# palabras que convierten un «sí …» en un cambio: «sí, pero a las 5», «sí, mejor mañana»
_BUT = {"pero", "mejor", "cambia", "cámbialo", "cambialo", "cámbiale", "cambiale", "cambiar", "espera", "aunque", "modifica",
        "corrige", "agrega", "añade", "agrégale", "agregale", "añádele", "anadele", "solo", "sólo", "excepto", "menos", "vez"}
# las acciones que se quedan en casa (anotar, guardar, borrar lo propio) aceptan un «sí» con palabras de más
# («sí gordo», «sí elimina el de Mariano»); enviar y llamar llegan a otra persona y siguen siendo estrictas
_LENIENT = {"note", "undo", ""}
# 0.34: «va a llover mañana» confirmó un borrado porque empezaba con «va». Un «sí» con palabras de más solo cuenta si esas
# palabras salen en la pregunta («sí, el de Juan»), son de cariño («sí gordo») o no dicen nada solas («sí son esos»).
_ENLACE = {"a", "al", "de", "del", "el", "la", "los", "las", "un", "una", "son", "todo", "todos", "todas", "ese", "esa", "esos", "esas",
           "ahora", "ahorita", "mismo", "nomás", "nomas", "también", "tambien", "pesos", "peso"}
_CARINO = {"gordo", "gorda", "amor", "mi", "jefe", "jefa", "hombre", "compa", "bro", "mija", "mijo", "reina", "corazón", "corazon", "vida",
           "carnal", "güey", "wey", "bonita", "linda", "querida"}
# también son verbos comunes: «va al taller», «sale el camión», «quiero ver el pedido» hablan de otra cosa
_ABRE_FRASES = {"va", "sale", "quiero", "vale", "procede", "correcto"}


# 0.32.1: raíces de una pregunta que ofrece anotar o mover algo («¿Anoto los 500 de Juan?», «¿Paso el pedido 12 a listo?»)
_ANOTAR = re.compile(r"\b(anot|apunt|registr|guard|agreg|pong|marc|paso\b|pase\b|avanz|entreg|abon|pag)")
_OTRA_COSA = re.compile(r"\b(record|recuerd|pendiente|idea|mand|envi|llam|escrib|mensaje|correo)")   # hablar de un pago no es ofrecer anotarlo


def numeros(texto: str) -> set[float]:
    """Los números de un texto, como cantidades: «$1,500.00» y «1500» son el mismo."""
    return {float(n.replace(",", "")) for n in re.findall(r"\d[\d,]*(?:\.\d+)?", texto or "")}


def _llano(texto: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFD", (texto or "").lower()) if not unicodedata.combining(c))


def ofrece_anotar(pregunta: str) -> bool:
    llana = _llano(pregunta)
    return bool(_ANOTAR.search(llana)) and not _OTRA_COSA.search(llana)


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
    app: str = ""        # 0.34: el mensaje va a un chat de esta app (el paquete), y a ningún otro que se llame igual
    destino: str = ""    # 0.34: cómo se nombra al preguntar: «el grupo Fiesta de Ana, en WhatsApp»; vacío = el chat
    para: str = ""       # 0.32.1: a qué herramienta pertenece («abaco», «filament.registrar_pago»), para no volver a preguntarle lo mismo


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
        self._aprobado: tuple[str, str, float] | None = None   # 0.32.1: (la pregunta que ya aprobó y aún no se hace, para qué herramienta, cuándo)

    # ---- 0.32.1: un solo «sí» por cosa. Si el usuario ya aprobó algo y falta hacerlo (Claude preguntó por su cuenta, o la app
    # pidió un dato después del sí), no se le vuelve a preguntar. Lo decide el código: solo vale si es lo mismo que aprobó.
    APROBADO_TTL = 180.0

    def aprueba(self, pregunta: str, para: str = "") -> None:
        """[para] vacío: la preguntó Claude por su cuenta y no se sabe para qué herramienta era."""
        self._aprobado = (pregunta, para, self._clock())

    def olvida_aprobado(self) -> None:
        self._aprobado = None

    def ya_aprobo(self, para: str, datos: list, raices: tuple[str, ...], ajenas: tuple[str, ...] = (), oido: str = "") -> bool:
        """¿Lo que se va a hacer es lo que ya aprobó? Cada número debe salir en la pregunta que aprobó o en lo que acaba de decir
        ([oido]), y al menos uno de los nombres también. Además debe ser la misma acción: la de [para]; o, si preguntó Claude,
        una pregunta con alguna de las [raices] y ninguna de las [ajenas] (un sí a «¿anoto el pago del 12?» no marca el 12 como
        entregado, ni lo de Filament Studio vale para Ábaco). Se gasta al usarse."""
        if self._aprobado is None or self._clock() - self._aprobado[2] > self.APROBADO_TTL:
            self._aprobado = None
            return False
        pregunta, de, _ = self._aprobado
        llana = _llano(pregunta)
        if de != para if de else (not any(r in llana for r in raices) or any(a in llana for a in ajenas)):
            return False
        conocido = f"{pregunta} {oido}"
        nums, palabras = numeros(conocido), set(re.findall(r"\w+", _llano(conocido)))
        nombres = []
        for d in (str(x) for x in datos if str(x).strip()):
            if numeros(d):
                if not numeros(d) <= nums:
                    return False
            else:
                nombres.append({w for w in re.findall(r"\w+", _llano(d)) if len(w) > 2})
        if nombres and not any(n & palabras for n in nombres):
            return False
        self._aprobado = None
        return True

    def _free(self) -> None:
        d = self.pending()
        if d is not None:   # dos preguntas en un turno: un «sí» solo podría responder a una, así que la segunda no se prepara
            raise ValueError(f"ya hay otra acción esperando el sí del usuario ({self.reprompt()}). "
                             "Pregunta solo por esa; esta NO quedó preparada.")

    def draft(self, chat: str, text: str, app: str = "", destino: str = "") -> str:
        self._free()
        self._pending, self._at = Draft(chat, text, app=app, destino=destino), self._clock()
        return self.reprompt()

    def propose(self, question: str, run: Callable[[], str], ok: Say = "Hecho.", fail: Say = "No pude hacerlo",
                learn: Callable[[str], None] | None = None, verb: str = "", wait: float = 0.0, local: bool = False,
                screen: str = "", para: str = "") -> str:
        """Deja una acción esperando el sí del usuario; el código, no el modelo, decide si se ejecuta."""
        self._free()
        self._pending, self._at = Draft("", question, run, ok, fail, learn, verb=verb, wait=wait, local=local, screen=screen, para=para), self._clock()
        return question

    def pending(self) -> Draft | None:
        if self._pending is not None and self._clock() - self._at > self._ttl:
            self._pending = None  # un borrador viejo no debe interceptar lo que se diga horas después
        return self._pending

    def reprompt(self) -> str:
        """La pregunta pendiente, para repetirla tal cual."""
        d = self._pending
        return "" if d is None else (d.text if d.run is not None else f"Para {d.destino or d.chat}: {d.text}. ¿La envío?")

    def por_decir(self, reply: str) -> str:
        """0.35: la pregunta pendiente si [reply] no la hace, o "" si ya la hace. La escribe el modelo, y un «sí» solo vale por lo que de verdad
        se oyó: deben estar todas las palabras de lo que se va a hacer (el orden y los signos no importan)."""
        d = self.pending()
        if d is None:
            return ""
        que = d.text if d.run is not None else f"{d.destino or d.chat} {d.text}"
        palabras = lambda t: set(re.findall(r"\w+", _llano(t)))
        return "" if "?" in reply and palabras(que) <= palabras(reply) else self.reprompt()

    @staticmethod
    def _kind(answer: str, verb: str = "send", question: str = "") -> str:
        words = re.sub(r"[^\wáéíóúüñ]+", " ", answer.lower()).split()
        if not words:
            return "other"
        if " ".join(words) in _NO_PHRASES:
            return "no"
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
        if verb == "note" and any(w in _SOFT or w in _YES for w in words) and all(w in _SOFT or w in _YES or w in _FILLER for w in words):
            return "yes"
        # repetir el número de la pregunta («sí, 500») confirma; uno distinto la corrige
        if verb in _LENIENT and (words[0] in _YES - _ACTIONS or words[0] in own) \
                and not any(w in _BUT for w in words) and numeros(answer) <= numeros(question):
            sueltas = _YES | own | _FILLER | _SOFT | _CARINO
            conocidas: set[str] = set()
            if words[0] not in _ABRE_FRASES:   # «va la vida», «sale el camión»: ahí ni los artículos cuentan
                sueltas |= _ENLACE
                conocidas = {_raiz(w) for w in re.findall(r"\w+", _llano(question))}
            raras = [w for w in words if w not in sueltas and not w.isdigit()]
            if all(_raiz(_llano(w)) in conocidas for w in raras):
                return "yes"
            if words[0] in ("sí", "si"):   # empezó con sí y siguió con algo que no sale en la pregunta: se vuelve a preguntar
                return "duda"
        return "other"

    def answer(self, text: str) -> str:
        """Consume el borrador pendiente. Devuelve "sent", "cancelled" (dijo que no), "unclear" (respuesta corta y confusa: se repite la pregunta) u "other" (habló de otra cosa)."""
        d = self.pending()
        if d is None:
            return "other"
        kind = self._kind(text, d.verb, d.text)
        if kind == "duda":
            if not d.reasked:
                d.reasked = True
                return "unclear"
            kind = "other"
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
                self._send(d.chat, d.text, d.app) if d.app else self._send(d.chat, d.text)
            return "sent"
        return "cancelled" if kind == "no" else "other"
