"""Códigos de un solo uso (banco, WhatsApp, correo): no se guardan ni se mandan a ningún lado."""
import re

HIDDEN = "(código de verificación oculto)"

_WORD = re.compile(r"c[oó]digo|clave|verifica|\botp\b|\bnip\b|\bpin\b|token|contraseña|password|passcode|\bcode\b", re.IGNORECASE)
# 4 a 8 cifras seguidas, o 3+3; no un importe ($4500, 1,200.50), una hora ni un teléfono de 10 cifras
_NUMBER = re.compile(r"(?<![\d$.,:])(?<!\$\s)(?:\d{4,8}|\d{3}[ -]\d{3})(?!\d|[.,:]\d)")


def has_code(text: str | None) -> bool:
    return bool(text and _WORD.search(text) and _NUMBER.search(text))
