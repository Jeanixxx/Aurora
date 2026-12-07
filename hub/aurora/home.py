from typing import Protocol


class HomeController(Protocol):
    def set_state(self, device: str, state: str) -> str: ...


class NullHome:
    """Domótica aún sin dispositivos: responde sin fallar."""

    def set_state(self, device: str, state: str) -> str:
        return "Aún no hay dispositivos de domótica configurados (sin dispositivos)."
