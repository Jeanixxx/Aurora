"""La lista de compras (0.28): cantidad, pasillo y tienda de cada cosa, lo que compras seguido y el texto para compartir.

Una compra sigue siendo un pendiente con list="compras" (misma tabla, mismo historial, misma sincronización sin conexión).
Lo que decide aquí el código, no el modelo:
- la cantidad se separa del nombre al apuntarla («2 kg de tortilla» → «2 kg» y «tortilla»);
- el pasillo se adivina por palabras conocidas; si la persona lo corrige, se aprende para esa cosa (hábito «pasillo»);
- «lo de siempre» solo sugiere: nunca agrega nada solo;
- compartir arma el texto; mandarlo es de la persona (la app abre el menú de compartir de Android).
"""
import re
import unicodedata
from datetime import datetime, timedelta

# el orden en que se recorre una tienda; «Otros» siempre al final
PASILLOS = ("Frutas y verduras", "Carnes y pescados", "Lácteos y huevo", "Panadería y tortillería", "Despensa", "Bebidas",
            "Congelados", "Limpieza", "Higiene y farmacia", "Mascotas", "Hogar y ferretería", "Otros")
OTROS = "Otros"

_WORDS = {
    "Frutas y verduras": "jitomate tomate tomatillo cebolla ajo papa papas zanahoria calabacita chile chiles aguacate limon limones "
                         "naranja naranjas platano platanos manzana manzanas pera uva uvas fresa fresas mango papaya pina sandia melon "
                         "lechuga espinaca brocoli pepino cilantro perejil elote nopal nopales champinones fruta frutas verdura verduras",
    "Carnes y pescados": "pollo pechuga res carne bistec molida cerdo puerco chuleta costilla pescado camaron atun salmon chorizo "
                         "jamon salchicha salchichas tocino",
    "Lácteos y huevo": "leche queso quesos yogur yogurt crema mantequilla huevo huevos requeson",
    "Panadería y tortillería": "pan bolillo bolillos telera tortilla tortillas tostadas galletas pastel",
    "Despensa": "arroz frijol frijoles azucar sal aceite harina pasta sopa atun cafe te avena cereal granola mayonesa catsup "
                "salsa especias canela pimienta consome lentejas garbanzo chocolate miel mermelada cajeta",
    "Bebidas": "agua garrafon garrafones refresco refrescos jugo jugos cerveza cervezas vino hielo",
    "Congelados": "helado nieve congelado congelados",
    "Limpieza": "jabon detergente cloro suavizante fabuloso pinol escoba trapeador esponja esponjas fibra bolsas basura "
                "servilletas toallas lavatrastes",
    "Higiene y farmacia": "papel shampoo champu acondicionador pasta cepillo desodorante rastrillo toallitas panales curitas "
                          "paracetamol ibuprofeno medicina pastillas vitaminas algodon crema",
    "Mascotas": "croquetas arena perro gato",
    "Hogar y ferretería": "foco focos pilas bateria baterias cinta pegamento tornillos clavos extension espuma colchon",
}


def _fold(s: str) -> str:
    s = unicodedata.normalize("NFD", (s or "").lower())
    return "".join(c for c in s if unicodedata.category(c) != "Mn").strip()


_KNOWN: dict[str, str] = {}
for _aisle, _list in _WORDS.items():
    for _w in _list.split():
        _KNOWN.setdefault(_w, _aisle)   # la primera gana: «atún» es Carnes y pescados, «crema» es Lácteos

# «2 kg de», «medio kilo de», «una docena de», «3», «1/2 litro de», «un paquete de»
_NUM = r"(?:\d+(?:[.,]\d+)?|\d+/\d+|medio|media|un|una|uno|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|doce)"
_UNIT = (r"(?:kg|kgs|kilo|kilos|kilogramos?|g|gr|grs|gramos?|l|lt|lts|litros?|ml|mililitros?|pz|pzs|piezas?|paquetes?|bolsas?|"
         r"latas?|cajas?|botellas?|frascos?|docenas?|rollos?|sobres?|cartones?|galones?)")
_QTY = re.compile(rf"^\s*(?P<qty>{_NUM}(?:\s+{_UNIT}\.?)?|{_UNIT})\s+(?:de\s+)?(?P<name>.+)$", re.IGNORECASE)
_ARTICLES = re.compile(r"^(?:el|la|los|las|unos|unas)\s+", re.IGNORECASE)


def separar(text: str) -> tuple[str, str]:
    """(nombre, cantidad) de lo que se apuntó. Sin cantidad clara: (texto, "")."""
    t = " ".join((text or "").split())
    m = _QTY.match(t)
    if m:
        qty, name = m.group("qty").strip(), m.group("name").strip()
        # «un», «una» solos no son cantidad que valga apuntar («una escoba» → escoba)
        if _fold(qty) in ("un", "una", "uno"):
            return name, ""
        return name, qty
    return _ARTICLES.sub("", t), ""


def _stem(w: str) -> list[str]:
    out = [w]
    if w.endswith("es") and len(w) > 4:
        out.append(w[:-2])
    if w.endswith("s") and len(w) > 3:
        out.append(w[:-1])
    return out


# frases que una sola palabra confundiría («pasta» de dientes no es de la despensa)
_PHRASES = (("pasta de dientes", "Higiene y farmacia"), ("pasta dental", "Higiene y farmacia"), ("papel de bano", "Higiene y farmacia"),
            ("papel higienico", "Higiene y farmacia"), ("crema para", "Higiene y farmacia"), ("comida para", "Mascotas"),
            ("agua mineral", "Bebidas"), ("papel aluminio", "Limpieza"))


def adivinar(name: str) -> str:
    """El pasillo por palabras conocidas, o «Otros»."""
    folded = _fold(name)
    for phrase, aisle in _PHRASES:
        if phrase in folded:
            return aisle
    for w in re.findall(r"[a-zñ]+", folded):
        for s in _stem(w):
            if s in _KNOWN:
                return _KNOWN[s]
    return OTROS


def clave(name: str) -> str:
    """Cómo se reconoce una cosa para aprender su pasillo y contar cuántas veces se compró."""
    return " ".join(_fold(name).split())[:80]


def pasillo(store, name: str) -> str:
    """El pasillo aprendido para esa cosa (la persona lo corrigió antes) o el adivinado."""
    learned = store.best_habit("pasillo", clave(name), 1)
    return learned if learned in PASILLOS else adivinar(name)


def aprender(store, name: str, aisle: str, now: datetime) -> None:
    """La persona eligió el pasillo de una cosa: la próxima vez sale ahí."""
    if aisle in PASILLOS:
        store.set_habit("pasillo", clave(name), aisle, now)


def valido(aisle: str | None) -> str | None:
    return aisle if aisle in PASILLOS else None


def tienda(text: str | None) -> str | None:
    t = " ".join((text or "").split())[:40]
    return t or None


def alta(store, text: str, qty: str | None = None, aisle: str | None = None) -> tuple[str, str, str]:
    """(nombre, cantidad, pasillo) de una compra nueva: lo que no venga se saca del texto o se adivina."""
    name = " ".join((text or "").split())
    if qty is None:
        name, qty = separar(name)
    return name, (qty or "").strip()[:40], valido(aisle) or pasillo(store, name)


def cambiar(store, id: int, now: datetime, qty: str | None = None, aisle: str | None = None, tienda_: str | None = None) -> bool:
    """Cambia cantidad, pasillo o tienda (None: se queda; "": se quita). Elegir el pasillo lo aprende para esa cosa."""
    item = store.task_item(id)
    if item is None or (aisle and valido(aisle) is None):
        return False
    ok = store.set_task_shop(id, qty=None if qty is None else qty.strip()[:40], aisle=aisle,
                             tienda=None if tienda_ is None else (tienda(tienda_) or ""))
    if aisle:
        aprender(store, item["text"], aisle, now)
    return ok


def sugerencias(store, now: datetime, days: int = 120, limit: int = 8) -> list[dict]:
    """Lo que se compró al menos dos veces en [days] días y no está ya en la lista: solo para sugerir."""
    bought = store.bought(now - timedelta(days=days))
    open_ = {clave(t["text"]) for t in store.open_shopping()}
    seen: dict[str, dict] = {}
    for b in bought:   # del más nuevo al más viejo
        k = clave(b["text"])
        if not k or k in open_:
            continue
        s = seen.setdefault(k, {"text": b["text"], "qty": b.get("qty") or "", "aisle": b.get("aisle") or pasillo(store, b["text"]),
                                "tienda": b.get("tienda") or "", "times": 0, "last": b["done_at"][:10]})
        s["times"] += 1
    out = sorted((s for s in seen.values() if s["times"] >= 2), key=lambda s: s["last"], reverse=True)
    out.sort(key=lambda s: -s["times"])   # estable: entre las de igual número de veces, la comprada más reciente primero
    return out[:limit]


def ordenar(items: list[dict]) -> list[tuple[str, list[dict]]]:
    """Las cosas por pasillo, en el orden de la tienda."""
    groups: dict[str, list[dict]] = {}
    for i in items:
        groups.setdefault(i.get("aisle") or OTROS, []).append(i)
    return [(a, groups[a]) for a in PASILLOS if a in groups]


def linea(i: dict) -> str:
    qty = (i.get("qty") or "").strip()
    name = i["text"]
    if not qty:
        return name
    return f"{qty} {name}" if re.match(r"^\d+$", qty) else f"{qty} de {name}"


def texto(items: list[dict], tienda_: str | None = None) -> str:
    """La lista para mandar por WhatsApp o pegar donde sea."""
    chosen = [i for i in items if not tienda_ or (i.get("tienda") or "") == tienda_]
    if not chosen:
        return ""
    head = "Lista de compras" + (f" para {tienda_}" if tienda_ else "")
    parts = [head]
    for aisle, group in ordenar(chosen):
        parts.append("")
        parts.append(aisle)
        parts.extend(f"- {linea(i)}" for i in group)
    return "\n".join(parts)
