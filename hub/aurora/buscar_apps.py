"""0.34: encontrar una herramienta en los catálogos de las apps de Jean por lo que él dijo («agrega una suscripción», «borra el pedido»).

Juntos pasan de doscientas herramientas: el modelo nunca los recibe enteros. Aquí se busca por palabras, sin acentos ni terminaciones, y
con los verbos que quieren decir lo mismo; lo que sale en el nombre pesa más que lo que sale en la descripción. Sin Claude y sin la red.
"""
import math
import re
import unicodedata

# lo que no dice qué se busca
_RELLENO = frozenset("""a al algo ante aqui asi con cosa cual cuales cuando de del desde e el ella en es esa ese eso esta este esto favor hay la
    las le les lo los me mi mis nada o ok para pero por porque pues que quien quiero puedes se si sin sobre su sus te tengo ti tu tus un una unas
    unos vez y ya yo aurora senor app apps herramienta""".split())
# verbos que quieren decir lo mismo → (una sola palabra, qué hace la herramienta)
_VERBOS = {
    "crear": ("create", "agrega agregar agregale agregame anade anadir anadele crea crear creame nuevo nueva nuevos nuevas alta mete meter suma sumar hazme"),
    "registrar": ("create", "anota anotar anotame apunta apuntar apuntame registra registrar guarda guardar gaste cobre compre vendi"),
    "cambiar": ("change", "cambia cambiar cambio cambiale edita editar corrige corregir modifica modificar ajusta ajustar actualiza actualizar pon poner ponle ponme"),
    "mover": ("change", "mueve mover muevela muevelo lleva llevar pasa pasar pasala pasalo acomoda acomodar traspasa"),
    "completar": ("change", "completa completar termina terminar termine hecho hecha marca marcar palomea listo"),
    "renombrar": ("change", "renombra renombrar"),
    "pausar": ("change", "pausa pausar deten detener para"),
    "borrar": ("delete", "borra borrar borrame elimina eliminar quita quitar quitame cancela cancelar tira tirar saca sacar desecha"),
    "ver": ("read", "ver ve dime muestra muestrame ensename ensena lista consulta cuanto cuanta cuantos cuantas busca buscar como revisa checa"),
}
_CANON = {w: v for v, (_, ws) in _VERBOS.items() for w in [v, *ws.split()]}
_CLASE = {v: c for v, (c, _) in _VERBOS.items()}
# nombres que él usa para lo mismo
_NOMBRES = {
    "prestamo": "deuda", "credito": "tarjeta", "abono": "pago", "abona": "pago", "abonar": "pago", "pagar": "pago", "pague": "pago", "pagado": "pago",
    "cobro": "cobrar", "gasta": "gasto", "gastar": "gasto", "presupuesto": "sobre", "sobres": "sobre",
    "tema": "modo", "oscuro": "modo", "claro": "modo", "noche": "modo", "launcher": "inicio", "fondo": "colchon", "msi": "mensualidad",
    "debo": "deuda", "prestaron": "deuda", "debe": "deben",
     "quincena": "pago", "nomina": "pago", "pantalla": "inicio",
}
_CLITICO = re.compile(r"(?:selo|sela|selos|selas|lo|la|los|las|le|les|me)$")


def llano(texto: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFD", str(texto or "").lower()) if unicodedata.category(c) != "Mn")


def _raiz(w: str) -> str:
    if w in _CANON:
        return _CANON[w]
    corto = _CLITICO.sub("", w)
    if len(corto) > 3 and corto in _CANON:   # «bórralo», «muévela»
        return _CANON[corto]
    if w in _NOMBRES:
        return _NOMBRES[w]
    s = re.sub(r"ciones$", "cion", w)
    s = re.sub(r"(?<=[aeo])s$", "", s) if len(s) > 3 else s
    return _NOMBRES.get(s, s)


def palabras(texto: str) -> list[str]:
    """Las palabras que dicen algo, ya reducidas y sin repetir, en su orden. «sobre» suelto es relleno; «el sobre», «sobres», no."""
    crudo = re.findall(r"[a-z0-9]+", llano(texto).replace("_", " "))
    out = []
    for i, w in enumerate(crudo):
        if w == "sobre" and i and crudo[i - 1] in ("el", "un", "mi", "crear", "cambiar", "quitar", "del", "este", "crea", "cambia", "quita", "borra"):
            pass
        elif w in _RELLENO:
            continue
        r = _raiz(w)
        if len(r) > 1 and r not in out:
            out.append(r)
    return out


def _casa(a: str, b: str) -> bool:
    """La misma palabra, o una que empieza igual («publica» y «publicacion», «material» y «materiales»)."""
    if a == b:
        return True
    corto = min(len(a), len(b))
    return corto >= 5 and a[:max(5, corto - 1)] == b[:max(5, corto - 1)]


def busca(tools: list, consulta: str, tope: int = 6) -> list:
    """Las herramientas (con name, description, params y kind) que más se parecen a lo pedido, la mejor primero; [] si ninguna."""
    quiere = palabras(consulta)
    if not quiere:
        return []
    hojas = [(palabras(t.name), palabras(t.description), palabras(" ".join([*t.params, *t.params.values()]))) for t in tools]

    def peso(q: str) -> float:   # lo que está en todas partes («pedido» en el taller) distingue menos
        n = sum(any(_casa(q, w) for w in nom + des) for nom, des, _ in hojas)
        return math.log(1 + len(hojas) / (1 + n))
    pesos = {q: peso(q) for q in quiere}
    clase = next((_CLASE[q] for q in quiere if q in _CLASE), "")
    cosas = [q for q in quiere if q not in _CLASE]
    puntos = []
    for i, (t, (nom, des, dat)) in enumerate(zip(tools, hojas)):
        p, cosa = 0.0, 0.0
        for q in quiere:
            donde = 3.0 if any(_casa(q, w) for w in nom) else 1.2 if any(_casa(q, w) for w in des) else 0.4 if any(_casa(q, w) for w in dat) else 0.0
            p += pesos[q] * donde
            if q in cosas:
                cosa += donde
        if cosas and not cosa:
            continue   # solo coincide el verbo: hay decenas que «agregan»
        if p <= 0:
            continue
        hace = getattr(t, "kind", "") or ("write" if getattr(t, "writes", False) else "read")
        if clase and (hace == clase or (hace == "write" and clase != "read")):
            p += 2.5
        elif clase in ("create", "change") and hace in ("create", "change"):
            p += 1.2
        p -= 0.15 * sum(1 for w in nom if not any(_casa(w, q) for q in quiere))   # «crear_meta» antes que «crear_compra_a_meses»
        puntos.append((-p, i, t))
    puntos.sort(key=lambda x: x[:2])
    if not puntos:
        return []
    mejor = -puntos[0][0]
    return [t for p, _, t in puntos[:tope] if -p >= mejor * 0.35]
