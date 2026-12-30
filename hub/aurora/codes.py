"""Códigos de un solo uso (banco, WhatsApp, correo): no se guardan ni se mandan a ningún lado.

0.34: el aviso se mira completo ([en_aviso]): la palabra puede venir en el título y el número en el texto. Antes de buscar se
tapa lo que se parece a un código y no lo es (precios, horas, fechas, teléfonos, folios), para no borrar de más.
"""
import re

HIDDEN = "(código de verificación oculto)"
VERSION = "1"   # sube si cambia la regla y conviene volver a limpiar lo ya guardado (ver inbox.py)

_WORD = re.compile(r"c[oó]digo(?! (?:postal|penal|civil|fuente|de barras|de [aá]rea|de descuento|promocional))|clave|verifica|"
                   r"\botp\b|\bnip\b|\bpin\b|token|contraseña|password|passcode|\bcode\b", re.IGNORECASE)
# 4 a 8 cifras seguidas, o 3+3; no la parte de un número más largo
_NUMBER = re.compile(r"(?<!\d)(?<!\d[.,:])(?:\d{4,8}|\d{3}[ -]\d{3})(?!\d|[.,:]\d)")
_LARGO = re.compile(r"(?<!\d)(?<!\d[.,:])(?:\d{5,8}|\d{3}[ -]\d{3})(?!\d|[.,:]\d)")
_NO_ES = re.compile(
    r"\$\s*\d[\d.,]*"                                                                  # $4500, $ 1,200.50
    r"|\b\d[\d.,]*\s?(?:pesos|mxn|usd|d[oó]lares|dls|km|kg|gr|ml|mm|cm|mts?|metros|litros|pzas?|piezas|puntos|pts|horas|hrs)\b|\b\d+\s?%"
    r"|\b\d{4}-\d{2}-\d{2}\b|\b\d{1,2}[/-]\d{1,2}[/-]\d{2,4}\b|\b(?:de|del|en|año) 20[2-3]\d\b"   # fechas y años
    r"|(?<!\d)\d{1,2}:\d{2}(?::\d{2})?(?!\d)"                                           # horas
    # teléfonos escritos en grupos, con el mismo separador (los de 10 cifras juntas ya no parecen un código)
    r"|(?<!\d)(?:\+?52[ -]?)?(?:1[ -])?(?:\(\d{2,3}\) ?\d{3,4}[ -]\d{4}|\d{2}([ -])\d{4}\1\d{4}|\d{3}([ -])\d{3}\2(?:\d{4}|\d{2}\2\d{2})|\d{2}([ -])\d{2}(?:\3\d{2}){3})(?!\d)"
    r"|(?:terminaci[oó]n|terminad[ao]|termina)(?: en)?:? ?\d{4}\b|[*•xX]{2,8} ?\d{4}\b"    # tarjeta terminación 4821
    r"|\b(?:pedido|folio|gu[ií]a|orden|ticket|factura)s?\s*(?:n[uú]mero|no\.|n[.°º])?\s*[:#]?\s*\d+", re.IGNORECASE)


def _tapa(text: str | None) -> str:
    return _NO_ES.sub(" · ", text or "")


def has_code(text: str | None) -> bool:
    """¿Este texto, por sí solo, trae un código?"""
    return bool(text and _WORD.search(text) and _NUMBER.search(_tapa(text)))


def en_aviso(titulo: str | None, texto: str | None) -> tuple[bool, bool]:
    """(el título trae un código, el texto trae un código), mirando los dos juntos: «Código de verificación» / «482913»."""
    en_titulo, en_texto = has_code(titulo), has_code(texto)
    if not en_texto and _WORD.search(titulo or ""):
        en_texto = bool(_NUMBER.search(_tapa(texto)))
    if not en_titulo and _WORD.search(texto or ""):   # «482913» / «es tu código»; «Generación 2026» es el nombre de un grupo
        en_titulo = bool(_LARGO.search(_tapa(titulo)) or _NUMBER.fullmatch((titulo or "").strip()))
    return en_titulo, en_texto


def oculta(titulo: str | None, texto: str | None) -> tuple[str | None, str | None]:
    """El título y el texto de un aviso, sin códigos."""
    en_titulo, en_texto = en_aviso(titulo, texto)
    return HIDDEN if en_titulo else titulo, HIDDEN if en_texto else texto
