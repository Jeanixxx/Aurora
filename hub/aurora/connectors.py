from dataclasses import dataclass
import re
from typing import Protocol


def safe_id(value: str) -> str:
    """Un id que va dentro de una URL: lo escribe el modelo (que lee contenido ajeno), así que no puede traer rutas."""
    if not re.fullmatch(r"[A-Za-z0-9_-]+", value or ""):
        raise ValueError("Ese id no es válido; búscalo primero.")
    return value


@dataclass
class ConnectorStatus:
    id: str
    name: str
    state: str  # "on" | "warn" | "off"
    detail: str


class Connector(Protocol):
    id: str
    name: str

    def status(self) -> ConnectorStatus: ...

    def tools(self) -> list: ...
