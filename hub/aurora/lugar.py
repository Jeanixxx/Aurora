"""Cada cosa en su lugar (0.34): ¿lo que dijo es recordatorio, pendiente, cita, compra, gasto, ingreso, idea, nota o un dato suyo?

El modelo a veces guardaba como nota algo que era un pendiente o un gasto, y ahí se perdía. Aquí el código lee la frase y dice el lugar
solo cuando hay señales claras; con duda contesta None («no sé») y manda el modelo. [en_su_lugar] lo usa como red: si una herramienta va a
guardar en otro lado, no guarda y le dice al modelo cuál usar, una sola vez por turno (si el modelo insiste, se guarda donde él dijo).
Lo que la persona nombra manda: «una nota», «en mis notas», «agrega un pendiente». «Anota que…» también es nota, salvo que hable de
algo por hacer («anota comprar pan»: Jean lo pidió así en 0.27 y 0.30) o de dinero que ya entró o salió («anota que gasté 60»).
"""
import re
import unicodedata
from dataclasses import dataclass, replace
from typing import Callable

from .compras import _KNOWN, _stem
from .similar import palabras, suena_a_tarea

RECORDATORIO, PENDIENTE, CITA, COMPRA, GASTO, INGRESO, IDEA, NOTA, RECUERDO = LUGARES = (
    "recordatorio", "pendiente", "cita", "compra", "gasto", "ingreso", "idea", "nota", "recuerdo")
DEL_SUPER = frozenset(_KNOWN) - {"perro", "gato", "agua", "te"}   # «ya no tengo perro» y «ya no hay agua» no son compras


@dataclass(frozen=True)
class Lugar:
    lugar: str
    explicito: bool = False   # la persona nombró el lugar («en mis notas», «agrega un pendiente»)


def _llano(s: str) -> str:
    """Minúsculas y sin acentos, con su ñ (los patrones de abajo están escritos así)."""
    t = unicodedata.normalize("NFD", unicodedata.normalize("NFC", (s or "").lower()).replace("ñ", "\x01"))
    return " ".join("".join(c for c in t if unicodedata.category(c) != "Mn").replace("\x01", "ñ").split())


_ENTRADA = re.compile(r"^(?:(?:oye|hey|aurora|ok|okey|bueno|mira|a ver|pues|este|por favor|porfa|porfis|ah|ay|tambien|y|entonces)\b[\s,.:]*)+")
_DIA = r"(?:hoy|pasado mañana|(?<!la )(?<!las )mañana|(?:el |este |proximo )(?:lunes|martes|miercoles|jueves|viernes|sabado|domingo)|el (?:dia )?\d{1,2}(?: de [a-z]+)?\b(?! (?:por ciento|porciento)))"
_HORA = (r"(?:a las? (?:\d{1,2}|una|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|once|doce)\b|\b\d{1,2}:\d{2}\b|\b\d{1,2} ?(?:am|pm)\b|al medio ?dia|a medianoche|"
         r"\ben (?:un[ao]?|media|\d+|dos|tres|cinco|diez|quince|veinte|treinta) (?:minutos?|horas?|rato|ratito)\b)")
_CON_DIA, _CON_HORA = re.compile(rf"\b{_DIA}"), re.compile(_HORA)
_CUANDO_AL_INICIO = re.compile(rf"^(?:(?:{_DIA}|{_HORA}|(?:en|por|de) la (?:mañana|tarde|noche)|temprano)[\s,]+)+")   # «mañana a las 8 tengo que…»

# lo que no es para guardar: preguntas, órdenes de otra clase, lo que ya pasó con la agenda
_OTRA = re.compile(r"\?|^(?:que(?! no se me)|quien|cual|cuando|cuanto|cuanta|cuantos|cuantas|donde|como|por que|para que)\b|"
                   r"^(?:dime|di|lee|leeme|muestra|muestrame|enseñame|busca|buscame|abre|cierra|llama|llamale|marca|marcale|manda|mandale|envia|enviale|dile|escribe a|escribele|"
                   r"contesta|responde|reproduce|pausa|sube|baja|borra|quita|elimina|cambia|mueve|pasa|tacha|palomea|termina|cancela|olvida|si|gracias)\b|"
                   r"^no\b(?! (?:me (?:gusta|encanta)|se me|olvidar|hay|tengo|queda))|^ya\b(?! (?:no|me|gaste|pague|cobre|compre|vendi|se (?:me |nos )?(?:acab|termin)))|"
                   r"^pon(?:me|le)? (?:musica|algo de|una cancion|el modo|la cancion)")

_NOMBRA_NOTA = re.compile(r"^(?:(?:anota|apunta|toma|haz|crea|escribe|guarda|agrega|pon|deja)(?:me|lo|la)?|quiero|necesito)(?: esto| eso)?(?: como| en)?(?: una?| mis?| las?| esta)? ?(?:nueva )?notas?\b(?! (?:de (?:remision|venta|credito|compra|consumo)|del cliente))|"
                  r"^notas?\s*[:,]|\b(?:en|a) (?:mis |las )notas\b|\bcomo nota\b")
_ANOTA = re.compile(r"^(?:(?:anota|apunta)(?:me|lo|la)?\b(?! a (?:la|el)\b)|(?:guarda|registra|escribe)(?:me)?(?=:| que\b| esto| este dato))[\s,:]*(?:(?:esto|ahi|este dato|el dato|un dato|esta informacion)\b[\s,:]*)?(?:de )?(?:que\b)?[\s,:]*|^(?:dato|para el registro)\s*:\s*")
_NOMBRA = (
    (COMPRA, re.compile(r"\b(?:a|en) (?:la |mi )?(?:lista de(?:l| la)? (?:las )?(?:compras?|super|mandado|despensa)|compras|lista de super)\b")),
    (PENDIENTE, re.compile(r"^(?:agrega|añade|pon|anota|apunta|crea|mete)\w*\b.{0,60}\b(?:pendientes?|tareas?)\b|^pendientes?\s*[:,]")),
    (IDEA, re.compile(r"^(?:tengo una |guarda (?:esta |una )?|apunta (?:esta |una )?|anota (?:esta |una )?|otra )?idea\b\s*(?:[:,]|para|de|que|nueva)|\bse me (?:ocurrio|acaba de ocurrir)\b|"
              r"\b(?:en|a) (?:mi |la )?(?:bandeja de )?eureka\b")),
)
_AVISA = re.compile(r"^(?:recuerdame|recordarme|avisame|despiertame|me recuerdas|me avisas|ponme? (?:un |una )?(?:recordatorio|alarma)|pon (?:un |una )?(?:recordatorio|alarma)|"
            r"(?:un |una )?(?:recordatorio|alarma)|crea(?:me)? (?:un )?recordatorio|hazme (?:un )?recordatorio)\b")
_AGENDA = re.compile(r"^(?:agenda|agendame|programa|programame|aparta|apartame)\b")
_QUIEN = (r"(?:cita|junta|reunion|consulta|entrevista|audiencia|boda|bautizo|posada|dentista|doctor|doctora|medico|comida con|cena con|desayuno con|cafe con|"
          r"llamada con|videollamada|clase de|examen)")
_CITA = re.compile(rf"\b(?:tengo|tenemos|hay|es|quede|quedamos|voy|vamos|me toca|ir a|nos vemos)\b.*\b{_QUIEN}\b|^(?:una |la |mi )?{_QUIEN}\b|"
           r"\b(?:quede|quedamos|nos vemos|me veo|voy a ver(?:me)?|tengo que ver|vamos a ver(?:nos)?)\b.{0,20}\b(?:con|a|al|en)\b(?! las? (?:\d|una))")

_NUM = (r"(?:\$ ?)?(?:\d[\d,.]*(?: mil)?|(?:(?:dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|quince|veinte|treinta) )?mil(?: \w+cientos)?|cien|ciento \w+|\w+cientos|quinientos|"
        r"veinte|treinta|cuarenta|cincuenta|sesenta|setenta|ochenta|noventa)(?: y \w+)?")
_MONTO = rf"{_NUM}(?= ?(?:pesos|varos|baros|pesitos|mxn|de\b|del\b|en\b|por\b|a\b(?! \d)|al\b|para\b|con\b|desde\b|hoy\b|ayer\b|[.,;]|$))"
_GASTO = re.compile(rf"\b(?:gaste|gastamos|pague|pagamos|di|desembolse|me gaste|me cobraron|me costo|me costaron|nos costo|acabo de (?:pagar|gastar)|(?:le )?(?:eche|puse|meti)|me salio en|me salio a|me salieron en)\b(?: como| unos| casi| los| otros| un total de)? {_MONTO}|"
            rf"\b(?:gaste|pague|compre|compramos|me gaste)\b(?!.*\bquiero\b).{{1,60}}?\b(?:por|en|a|de a|fueron|son) (?:\$ ?)?{_NUM}(?= ?(?:pesos|varos|baros|pesitos|mxn|[.,;]|$))|"
            rf"\b(?:gaste|pague|compre|cargue|eche)\b.{{0,60}}?(?:\$ ?\d|{_NUM} (?:pesos|varos|baros|pesitos))")
_INGRESO = re.compile(rf"^(?!.*\b\d+ a \d+\b).*\b(?:me (?:pagaron|pago|depositaron|deposito|dieron|transfirieron|transfirio|cayeron|cayo|abonaron|abono)|cobre|vendi|gane|recibi)\b.{{0,40}}?(?:\$ ?\d|{_MONTO})")
_FUTURO = re.compile(r"\b(?:tengo que|hay que|debo|quiero|voy a|vamos a|me van a|van a|cuando|si) ")

_COMPRAR = re.compile(r"^(?:(?:tengo que|hay que|debo|necesito|necesitamos|falta|me falta|nos falta|hace falta|quiero|ocupo|no se me olvide|no olvidar|recordar) )?comprar(?:le|me|les)?\b (?!tiempo)")
_SE_ACABO = re.compile(r"^(?:ya )?(?:se (?:me |nos )?(?:acabo|acabaron|termino|terminaron|esta acabando|estan acabando)|ya no (?:hay|tengo|tenemos|queda|quedan)|falta|faltan|me falta|nos falta|hace falta|necesito|necesitamos|ocupo|compra) "
               r"(?:mas |ya )?(?:el |la |los |las |un |una |unos |unas )?(?:\d+ |dos |tres |medio |media )?(?:(?:kilo|kilos|kg|litro|litros|paquete|bolsa|caja|docena)s? de )?(?P<que>\w+)")

_MEDIDA = frozenset("y e de del el la los las un una unos unas mas tambien dos tres cuatro cinco seis medio media kilo kilos kg litro litros paquete paquetes bolsa caja docena".split())
_HACER = re.compile(r"^(?:(?:tengo|tenemos) que|hay que|debo|necesito|falta|me falta|nos falta|no se me (?:olvide|vaya a olvidar)|que no se me olvide|no olvidar|recordar) (?P<v>\w*(?:ar|er|ir)(?:me|te|se|le|les|lo|la|los|las|selo|sela)?)\b")
# «tengo que contarte algo» es plática, no algo por hacer
_PLATICA = re.compile(r"\b(?:contar|decir|confesar|preguntar|platicar|pedir|agradecer)te|^(?:tengo que|hay que|debo|necesito) (?:ver(?! a\b| al\b)|admitir|reconocer|aceptar|pensar|creer|descansar|dormir|ver si|saber|entender|ser|estar|tener|decir que|calmarme|relajarme|irme)\b|"
                      r"^\w+(?:ar|er|ir)(?: \w+){0,3} (?:es|esta|son|fue|seria|cuesta|me)\b")

_MIO = re.compile(r"^(?:recuerda que |aprende que |quiero que sepas que |para que sepas,? |que sepas que )?(?:"
          r"(?:a mi )?no me gustan?\b|(?:a mi )?me (?:gustan?|encantan?|chocan?|molestan?)\b(?! (?:que|como|cuando|esta|este|estas|estos|esa|ese|eso|esto|la cancion|tu)\b)|prefiero\b|odio\b|"
          r"me llamo\b|soy de\b|vivo en\b|trabajo (?:en|de)\b(?! (?:eso|esto|ello|algo))|naci en\b|"
          r"mi (?:\w+ )?(?:favorit[oa]|preferid[oa])\b|mi (?:esposa|esposo|novia|novio|mama|papa|hermana|hermano|hija|hijo|perro|perra|gato|gata|abuela|abuelo|jefe|jefa|tia|tio|prima|primo) (?:se llama|cumple(?! \d))\b|"
          r"mi (?:cumpleaños|talla|signo|numero de zapato) es\b)")


def _separa(t: str) -> tuple[str, bool]:
    """(la frase sin «oye Aurora» ni «anota que», si dijo «anota…»)."""
    t = _ENTRADA.sub("", _llano(t)).strip()
    m = _ANOTA.match(t)
    return (t[m.end():].strip(" ,:"), True) if m and m.end() < len(t) else (t, False)


def _puro_super(t: str) -> bool:
    """«leche y dos kilos de huevo»: solo cosas de la despensa, sin nada más."""
    resto = [w for w in re.findall(r"[a-zñ]+", t) if w not in _MEDIDA]
    return bool(resto) and len(resto) <= 8 and all(any(s in DEL_SUPER for s in _stem(w)) for w in resto)


def lugar(dicho: str) -> Lugar | None:
    """El lugar claro de lo que dijo la persona, o None si no se sabe."""
    entera = _ENTRADA.sub("", _llano(dicho)).strip(" .!¡¿")
    t, anota = _separa(dicho)
    t = t.strip(" .!¡¿")
    if not t:
        return None
    if _NOMBRA_NOTA.search(entera):   # nombró la nota: se respeta aunque hable de comprar o pagar
        return Lugar(NOTA, True)
    if _OTRA.search(entera):
        return Lugar(IDEA, True) if re.search(r"\bse me ocurrio\b", entera) and "?" not in entera else None
    for donde, patron in _NOMBRA:
        if patron.search(entera) and not re.search(r"\bno tengo (?:ni )?idea\b", entera):
            return Lugar(donde, True)
    dia, hora = bool(_CON_DIA.search(t)), bool(_CON_HORA.search(t))
    if _AVISA.search(entera):   # «recuérdame…» sin cuándo no puede sonar: que decida el modelo
        return Lugar(RECORDATORIO, True) if dia or hora else None
    # dinero que ya entró o salió, con su monto
    if not _FUTURO.search(t):
        if _INGRESO.search(t):
            return Lugar(INGRESO)
        if _GASTO.search(t):
            return Lugar(GASTO)
    if _AGENDA.search(entera):
        return Lugar(CITA, True) if hora else None
    corta = _CUANDO_AL_INICIO.sub("", t)   # sin el «mañana a las 8» de enfrente, para ver con qué empieza lo que hay que hacer
    if _PLATICA.search(corta):
        return Lugar(NOTA) if anota else None
    if _COMPRAR.search(corta):
        return Lugar(COMPRA) if not hora else None
    m = _SE_ACABO.search(corta)
    if not hora and (m and any(s in DEL_SUPER for s in _stem(m["que"])) or (anota or t != entera) and _puro_super(t)):
        return Lugar(COMPRA)
    if hora and not anota and _CITA.search(t) and not re.search(r"\b(?:ayer|tuve|tuvimos|fue|estuvo)\b", t):
        return Lugar(CITA)
    if _HACER.search(corta) or (suena_a_tarea(corta) and re.match(r"(?:ir (?:a|por)|\w+(?:ar|er|ir)(?:le|les|lo|la|los|las)?)\b", corta)):
        return Lugar(RECORDATORIO if hora else PENDIENTE)
    if anota:   # «anota que el filtro mide 20»: se respeta, pero no le quita al modelo nada que quiera poner en otro lado
        return Lugar(NOTA)
    if _MIO.search(t):
        return Lugar(RECUERDO)
    return None


# ---------------------------------------------------------------- la red

# herramienta → (cómo se llama lo que guarda, en qué lugares está bien)
GUARDAN: dict[str, tuple[str, set[str]]] = {
    "add_note": ("una nota", {NOTA}),
    "remember": ("un dato suyo", {RECUERDO, NOTA}),
    "guardar_idea": ("una idea", {IDEA, NOTA}),
    "add_task": ("un pendiente", {PENDIENTE, RECORDATORIO}),
    "set_reminder": ("un recordatorio", {RECORDATORIO, PENDIENTE, CITA, RECUERDO}),
    "add_event": ("una cita", {CITA, RECORDATORIO, RECUERDO}),
    "gcal_add": ("una cita", {CITA, RECORDATORIO, RECUERDO}),
}
EN_COMPRAS = {COMPRA, PENDIENTE}   # add_task con lista=compras
USA = {
    RECORDATORIO: ("set_reminder", "un recordatorio", "set_reminder con su día y hora"),
    PENDIENTE: ("add_task", "un pendiente", "add_task (con dia si dijo para cuándo)"),
    CITA: ("add_event", "una cita", "add_event con su hora"),
    COMPRA: ("add_task", "algo por comprar", "add_task con lista=compras"),
    GASTO: ("anotar_en_abaco", "un gasto que ya hizo", "anotar_en_abaco con tipo=gasto"),
    INGRESO: ("anotar_en_abaco", "dinero que ya recibió", "anotar_en_abaco con tipo=ingreso (o usar_app si es el pago de un pedido del taller)"),
    IDEA: ("guardar_idea", "una idea", "guardar_idea"),
    NOTA: ("add_note", "una nota", "add_note con es_nota=true"),
    RECUERDO: ("remember", "un dato estable suyo", "remember"),
}


def _partes(dicho: str) -> list[str]:
    """Las cosas distintas de una frase larga: «mañana llevo el coche a las 8, y se acabó la leche»."""
    return [p.strip() for p in re.split(r"[.;\n]+|,\s*(?:y\s+|también\s+|además\s+)?|\s+y\s+(?=(?:también|además|tengo|hay|se|me|compr|anota|apunta|recu|agr|ya|gast|pagu)\w*)", dicho or "") if p.strip()]


def lugar_de(dicho: str, texto: str) -> Lugar | None:
    """El lugar de [texto] (lo que el modelo va a guardar) según lo que dijo la persona. None si lo que va a guardar no sale de
    ahí («sí, anótalo») o si dijo varias cosas y no está claro cuál es esta."""
    mias = palabras(texto)
    if not mias & palabras(dicho):
        return None
    todo, sueltas = lugar(dicho), [(p, lugar(p)) for p in _partes(dicho)]
    if len({x.lugar for _, x in sueltas if x}) <= 1:
        return todo
    if todo and todo.explicito and todo.lugar == NOTA:   # «anota una nota: comprar no es urgente, y…»
        return todo
    cerca = sorted(((len(mias & palabras(p)), i) for i, (p, _) in enumerate(sueltas)), reverse=True)
    if cerca[0][0] == 0 or (len(cerca) > 1 and cerca[1][0] == cerca[0][0]):
        return None
    return sueltas[cerca[0][1]][1]


def en_su_lugar(tools: list, agent: Callable[[], object], dicho: Callable[[], str]) -> list:
    """Las mismas herramientas; las de GUARDAN avisan al modelo si lo que dijo la persona va claramente en otro lugar. No guardan esa
    vez; solo pasa en una vuelta por turno, así que si el modelo insiste se respeta. [agent]: con paso() → (turno, vuelta)."""
    hay = {t.name for t in tools}
    avisado: list[tuple[int, int]] = []

    def envuelve(t) -> Callable[..., str]:
        nombre, bien = GUARDAN[t.name]

        def run(**kwargs):
            texto = str(kwargs.get("text") or kwargs.get("title") or kwargs.get("texto") or "")
            va = lugar_de(dicho(), texto)
            if t.name == "add_note" and va and va.lugar == NOTA and va.explicito:
                return t.fn(**{**kwargs, "es_nota": True})   # la pidió como nota: no se manda a Pendientes
            compras = t.name == "add_task" and str(kwargs.get("lista") or "").strip().lower() == "compras"
            if va is None or (va.lugar == NOTA and not va.explicito) or va.lugar in (EN_COMPRAS if compras else bien):
                return t.fn(**kwargs)
            if t.name == "add_note" and va.lugar in (PENDIENTE, COMPRA) and suena_a_tarea(texto) and not _CON_DIA.search(_llano(dicho())):
                return t.fn(**kwargs)   # la herramienta ya lo pone sola en Pendientes o Compras, sin otra vuelta
            usa, es, como = USA[va.lugar]
            paso = agent().paso()
            if usa not in hay or any(p[0] == paso[0] and p != paso for p in avisado):
                return t.fn(**kwargs)
            avisado[:] = [paso]
            return (f"NO guardado todavía: por lo que dijo el usuario esto es {es}, no {nombre}. Usa {como}, sin preguntarle. "
                    "Si estás seguro de que va aquí, repite la misma llamada y se guarda.")
        return run
    return [replace(t, fn=envuelve(t)) if t.name in GUARDAN else t for t in tools]
