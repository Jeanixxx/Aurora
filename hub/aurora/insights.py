"""Reconoce avisos de otras apps (entregas, rendimiento, trabajo) para ofrecer algo útil. Solo OFRECE: nada se hace sin «sí».
El aviso es un dato: de él solo se cita un fragmento corto y limpio, y las órdenes las decide siempre la persona."""
import re
from dataclasses import dataclass

# fragmentos del nombre de paquete (nunca mensajería: ahí cualquiera puede escribir lo que quiera)
DELIVERY_APPS = ("amazon.mshop", "mercadolibre", "dhl", "fedex", "estafeta", "com.ups", "paquetexpress", "redpack",
                 "99minutos", "aliexpress", "temu", "shein", "correos", "rappi", "ubereats", "didi.food")
PERFORMANCE_APPS = ("strava", "garmin", "fitbit", "shealth", "samsung.health", "zepp", "mifitness", "huawei.health", "nike",
                    "runtastic", "whoop", "ouraring", "apps.fitness", "wellbeing", "polar", "suunto")
# solo apps de tareas: en correo y chats (Gmail, Teams, Slack, Outlook) cualquiera escribe lo que quiera, y Aurora no debe repetirlo
WORK_APPS = ("notion", "trello", "asana", "atlassian", "jira", "todoist", "clickup")

_DELIVERY = re.compile(r"\b(lleg[aó]|llegar[aá]|entrega|entregad|en camino|repartidor|paquete|pedido)\b", re.IGNORECASE)
_PERFORMANCE = re.compile(r"\b(meta|logro|récord|record|completaste|terminaste|cumpliste|entrenamiento|carrera|pasos|km|"
                          r"minutos activos|sueño|durmiste|calor[ií]as)\b", re.IGNORECASE)
_WORK = re.compile(r"\b(te asign|asignad|tarea|vence|vencimiento|fecha l[ií]mite|deadline|urgente|reuni[oó]n)\w*", re.IGNORECASE)
# así se ven el phishing y los avisos de cuenta: nunca se repiten ni se convierten en tarea
_SUSPECT = re.compile(r"verific|contraseña|tu cuenta|acceso|haz clic|da clic|inicia sesi|bloque|suspend|c[oó]digo|token|premio", re.IGNORECASE)
_PROMO = re.compile(r"oferta|descuento|cup[oó]n|promo|%|env[ií]o gratis|compra ya|suscr[ií]be|premium|prueba gratis", re.IGNORECASE)


# chats y correo: aquí sí se ofrece algo, pero solo si el texto trae un evento Y una fecha (y nunca se obedece)
MESSAGE_APPS = ("whatsapp", "com.google.android.gm", "telegram", "com.microsoft.office.outlook", "android.apps.messaging",
                "samsung.android.messaging")
_EVENT = re.compile(r"\b(cita|reuni[oó]n|junta|evento|fiesta|boda|cumplea[ñn]os|cumple|cena|comida|desayuno|vuelo|entrevista|examen|"
                    r"consulta|pago|vence|vencimiento|entrega|graduaci[oó]n|bautizo|posada|partido|concierto|clase)\b", re.IGNORECASE)
_DATE = re.compile(r"\b(hoy|mañana|pasado mañana|lunes|martes|mi[eé]rcoles|jueves|viernes|s[aá]bado|domingo|"
                   r"\d{1,2}\s+de\s+(enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|octubre|noviembre|diciembre)|"
                   r"\d{1,2}/\d{1,2}|a las \d{1,2})\b", re.IGNORECASE)


@dataclass(frozen=True)
class Insight:
    kind: str       # entrega | rendimiento | trabajo (para no repetirse ni mezclarse)
    label: str      # cómo se le llama en lo que se recuerda del intercambio
    message: str    # lo que Aurora dice


def snippet(title: str | None, text: str | None, size: int = 60) -> str:
    """Un fragmento corto, de una línea y sin ligas ni números largos (pueden ser guías, códigos o datos privados)."""
    raw = (text or title or "").strip().splitlines()[-1:] or [""]
    clean = re.sub(r"https?://\S+|\d{6,}", "", raw[0])
    clean = re.sub(r"[\x00-\x1f\"«»]", " ", clean)
    return " ".join(clean.split())[:size].rstrip(" .,;:")


def _rule(app: str, apps: tuple[str, ...], pattern: re.Pattern, body: str) -> bool:
    return any(a in app for a in apps) and bool(pattern.search(body)) and not _PROMO.search(body) and not _SUSPECT.search(body)


def detect_insight(app: str, title: str | None, text: str | None) -> Insight | None:
    app = (app or "").lower()
    body = f"{title or ''}. {text or ''}"
    what = snippet(title, text)
    if not what:
        return None
    if _rule(app, DELIVERY_APPS, _DELIVERY, body) and "?" not in body:   # una pregunta es el chat del vendedor, no un envío
        return Insight("entrega", "entrega", f"Señor, su pedido tiene novedades: {what}. Si gusta se lo dejo como recordatorio: dígame «recuérdamelo».")
    if _rule(app, PERFORMANCE_APPS, _PERFORMANCE, body):
        return Insight("rendimiento", "rendimiento", f"Señor, vi esto de su rendimiento: {what}. Si gusta lo anoto en sus notas: dígame «anótalo».")
    if _rule(app, WORK_APPS, _WORK, body):
        return Insight("trabajo", "trabajo", f"Señor, tiene un aviso de trabajo: {what}. Si gusta lo agrego a sus pendientes: dígame «agrégalo».")
    if any(a in app for a in MESSAGE_APPS) and _EVENT.search(body) and _DATE.search(body) \
            and not _PROMO.search(body) and not _SUSPECT.search(body):
        source = "un correo" if ("gm" in app.split(".")[-1] or "outlook" in app) else "un mensaje"
        who = snippet(None, title, 30)
        return Insight("evento", f"{source} con una fecha",
                       f"Señor, en {source}{f' de {who}' if who else ''} mencionan una fecha: «{what}». "
                       "¿Quiere que se lo deje como recordatorio? Dígame «recuérdamelo».")
    return None
