"""Reconoce avisos de compra de apps de banco para ofrecer anotarlos. Solo OFRECE: anotar sigue pidiendo «sí»."""
import re

# fragmentos del nombre de paquete: solo apps de dinero, nunca mensajería (un «te cargo $500» de un chat no cuenta)
BANK_APPS = ("bancomer", "bbva", "santander", "banorte", "banamex", "hsbc", "nu.production", "mercadopago", "heybanco",
             "banregio", "scotiabank", "klar", "bancoazteca", "inbursa", "walletnfcrel")
_CHARGE = re.compile(r"\b(compra|cargo|pagaste|compraste|retiro|retiraste|pago realizado)\b", re.IGNORECASE)
_NOT = re.compile(r"rechazad|declinad|no pasó|recibiste|abono|dep[oó]sito|devoluci|reembolso|promoci|oferta|\bhasta\b|"
                  r"meses sin intereses|te prestamos|\bgana|regalo|cashback|sorteo|participa|aprovecha|"
                  r"pag\w* (?:de |a )?tu tarjeta", re.IGNORECASE)
_AMOUNT = re.compile(r"\$\s?(\d{1,3}(?:,\d{3})+(?:\.\d{1,2})?|\d{1,9}(?:\.\d{1,2})?)(?!\d)")   # completo: «$4500» no es 450
_SHOP = re.compile(r"\ben\s+([A-Za-zÁÉÍÓÚÑáéíóúñ0-9][\w&.'* -]{1,30}?)(?=\s+(?:con|el|por|a las)\b|[.,;:!]|$)")


def detect_charge(app: str, title: str | None, text: str | None) -> tuple[float, str | None] | None:
    """(monto, comercio) si es un aviso claro de que salió dinero; si hay duda, None."""
    if not any(b in (app or "").lower() for b in BANK_APPS):
        return None
    body = f"{title or ''}. {text or ''}"
    amount = _AMOUNT.search(body)
    if not amount or not _CHARGE.search(body) or _NOT.search(body):
        return None
    value = float(amount[1].replace(",", ""))
    if not value:
        return None
    shop = _SHOP.search(text or "")
    return value, shop[1].strip() if shop else None
