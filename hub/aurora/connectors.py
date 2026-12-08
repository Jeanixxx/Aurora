from dataclasses import dataclass
from typing import Protocol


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
