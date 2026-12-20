def system_text(call: dict) -> str:
    """El system de una petición a Claude como texto (desde 0.25 viaja en bloques para la caché de prompt)."""
    s = call["system"]
    return s if isinstance(s, str) else "".join(b["text"] for b in s)
