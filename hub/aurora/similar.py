"""¿Son la misma cosa? (0.27). Un pendiente y un recordatorio con casi el mismo texto suelen ser lo mismo apuntado dos veces:
al tachar uno, el otro se quedaba vivo. Aquí se compara texto sin acentos ni palabras de relleno; nunca se borra nada:
solo se avisa (al crear) o se enseña en pares para que la persona elija.
"""
import re
import unicodedata
from itertools import combinations

# palabras que no distinguen una cosa de otra
RELLENO = frozenset("""a al ante con de del el en la las lo los mi mis su sus tu tus un una unos unas y o que por para
    le les me te se ya hoy manana pasado recordar recuerdame recordatorio pendiente tengo hay ir que es""".split())
# lo que empieza algo por hacer: «comprar…», «tengo que…», «hay que…», «no olvidar…»
_TAREA = re.compile(r"^\s*(tengo que|hay que|debo|necesito|no olvidar|no olvides|falta|pendiente:?\s)|"
                    r"^\s*(comprar|llevar|llevarle|traer|recoger|ir por|ir a|hacer|llamar|llamarle|pagar|enviar|mandar|mandarle|"
                    r"entregar|conseguir|cotizar|preguntar|preguntarle|revisar|desparasitar|ayudar|sacar|cortar|confirmar|buscar|"
                    r"agendar|cambiar|limpiar|arreglar|reparar|terminar|fabricar|imprimir|cobrar|depositar|recordarle)\b",
                    re.IGNORECASE)


def palabras(text: str) -> frozenset[str]:
    """Las palabras que sí distinguen, sin acentos ni mayúsculas."""
    plain = "".join(c for c in unicodedata.normalize("NFD", (text or "").lower()) if unicodedata.category(c) != "Mn")
    return frozenset(_raiz(w) for w in re.findall(r"[a-z0-9]+", plain) if w not in RELLENO and len(w) > 1)


def _raiz(w: str) -> str:
    """«llevarle» y «llevar», «facturas» y «factura»: la misma palabra."""
    for end in ("selo", "sela", "rle", "rles", "rlo", "rla", "rse"):
        if w.endswith(end) and len(w) - len(end) >= 3:
            w = w[: -len(end)] + "r"
            break
    return w[:-1] if len(w) > 4 and w.endswith("s") else w


def parecidos(a: str, b: str) -> bool:
    """True si dos textos nombran la misma cosa («llevar factura a mi tía» y «llevarle la factura a la tía»)."""
    a_, b_ = palabras(a), palabras(b)
    if not a_ or not b_:
        return False
    if a_ == b_:
        return True
    small, big = sorted((a_, b_), key=len)
    shared = len(small & big)
    # casi todas las palabras de la frase corta están en la larga, y no es una sola palabra suelta
    return shared >= 2 and shared / len(small) >= 0.75 and shared / len(big) >= 0.5


def suena_a_tarea(text: str) -> bool:
    """«Comprar espuma», «llevar el panal», «tengo que…»: algo por hacer, no un dato para guardar."""
    return bool(_TAREA.search(text or ""))


def pares(items: list[dict], descartados: set[str]) -> list[dict]:
    """Los pares de cosas abiertas que parecen la misma. Cada cosa: {"kind", "id", "text", "when"}.
    [descartados]: llaves de pares que la persona ya dijo que son distintos. Devuelve [{"a", "b", "key"}]."""
    out = []
    for a, b in combinations(items, 2):
        key = llave(a, b)
        if key not in descartados and parecidos(a["text"], b["text"]):
            first, second = sorted((a, b), key=lambda i: f"{i['kind']}:{i['id']}")
            out.append({"a": first, "b": second, "key": key})
    return out


def llave(a: dict, b: dict) -> str:
    """Llave estable de un par, sin importar el orden: «reminder:4|task:9»."""
    return "|".join(sorted((f"{a['kind']}:{a['id']}", f"{b['kind']}:{b['id']}")))
