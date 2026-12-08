from dataclasses import dataclass
from datetime import datetime

from .config import Config


@dataclass
class Notification:
    app: str
    chat: str | None
    text: str | None
    key: str
    ts: datetime


class Inbox:
    def __init__(self, config: Config):
        self._config = config
        self._items: list[Notification] = []

    def ingest(self, n: Notification) -> bool:
        if n.app in self._config.excluded_apps:
            return False
        if n.chat is not None and n.chat in self._config.excluded_chats:
            return False
        self._items = [x for x in self._items if x.key != n.key]   # WhatsApp reutiliza la clave al actualizar
        self._items.append(n)
        del self._items[:-50]
        return True

    def unread(self) -> list[Notification]:
        return list(self._items)
