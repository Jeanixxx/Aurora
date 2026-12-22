"""0.31: el timbre (ntfy por UnifiedPush). Cuando hay una orden para el teléfono y nadie la recogió en un momento, el hub
toca el timbre: un aviso corto, sin contenido, a la dirección que la app registró (POST /push). La app despierta y pide
la orden por el camino de siempre (GET /commands). Si el teléfono ya estaba esperando, el timbre no suena.

Como un timbre de la casa: dice «hay algo para ti», nunca qué es. Lo que viaja por ntfy es siempre el mismo texto.
La dirección la da la app de ntfy del teléfono (distribuidor de UnifiedPush); el hub solo la guarda y le manda el aviso.
"""
import ipaddress
import logging
import threading
import time
from typing import Callable
from urllib.parse import urlsplit

SETTING = "push_endpoint"   # dónde se guarda la dirección que registró la app
AVISO = b"aurora"           # lo único que viaja: ni texto de la orden, ni de quién es, ni nada tuyo
ESPERA = 1.5                # segundos antes de tocar: si la app recoge la orden antes, no hace falta
PAUSA = 5.0                 # entre dos timbres seguidos (ntfy.sh limita las ráfagas)
MAX_LARGO = 500


def direccion_valida(url: str) -> str | None:
    """None si la dirección sirve; si no, por qué. https a cualquier servidor, o http solo dentro de tu red o Tailscale
    (un ntfy propio en la PC). Sin usuario ni contraseña dentro de la dirección."""
    raise NotImplementedError


class Timbre:
    def __init__(self, store, post: Callable[[str, bytes], int] | None = None, clock: Callable[[], float] = time.monotonic,
                 espera: float = ESPERA, pausa: float = PAUSA, timer=threading.Timer):
        self._store, self._clock, self._espera, self._pausa, self._timer = store, clock, espera, pausa, timer
        self._post = post or _post

    def direccion(self) -> str:
        """La dirección registrada, o vacío."""
        raise NotImplementedError

    def guardar(self, url: str) -> str | None:
        """Guarda la dirección que mandó la app. None si quedó; si no, el motivo."""
        raise NotImplementedError

    def olvidar(self) -> None:
        raise NotImplementedError

    def avisar(self, sigue_ahi: Callable[[], bool]) -> None:
        """Hay una orden nueva: en [espera] segundos, si [sigue_ahi]() (nadie la recogió), toca el timbre una vez."""
        raise NotImplementedError

    def tocar(self) -> bool:
        """Toca ya (si hay dirección y no se tocó hace menos de [pausa]). True si el servidor de ntfy lo aceptó."""
        raise NotImplementedError


def _post(url: str, body: bytes) -> int:
    import httpx
    return httpx.post(url, content=body, timeout=5.0, headers={"Content-Type": "text/plain"}).status_code


log = logging.getLogger("aurora.timbre")
_ = (ipaddress, urlsplit, MAX_LARGO, AVISO, SETTING)
