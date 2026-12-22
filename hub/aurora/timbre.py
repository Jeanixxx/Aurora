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
    url = (url or "").strip()
    if not url or len(url) > MAX_LARGO:
        return "la dirección del timbre falta o es demasiado larga"
    try:
        partes = urlsplit(url)
        host = partes.hostname or ""
    except ValueError:
        return "la dirección del timbre no se entiende"
    if partes.scheme not in ("https", "http") or not host:
        return "la dirección del timbre debe empezar con https://"
    if partes.username or partes.password:
        return "la dirección del timbre no puede llevar usuario ni contraseña"
    if partes.scheme == "http" and not _de_casa(host):
        return "fuera de tu red, la dirección del timbre debe ser https"
    return None


def _de_casa(host: str) -> bool:
    """Un nombre sin puntos (la PC en la red de la casa o en Tailscale) o una IP de tu red o de Tailscale."""
    from .api import trusted_client
    if "." not in host and ":" not in host:
        return True
    try:
        ipaddress.ip_address(host)
    except ValueError:
        return host.endswith(".ts.net")
    return trusted_client(host)


class Timbre:
    def __init__(self, store, post: Callable[[str, bytes], int] | None = None, clock: Callable[[], float] = time.monotonic,
                 espera: float = ESPERA, pausa: float = PAUSA, timer=threading.Timer):
        self._store, self._clock, self._espera, self._pausa, self._timer = store, clock, espera, pausa, timer
        self._post = post or _post
        self._lock = threading.Lock()
        self._armado = False      # ya hay un timbre programado: otra orden en el mismo momento no programa otro
        self._ultimo = None       # cuándo sonó por última vez
        self._fallo = None        # cuándo se dejó escrito el último fallo (uno por minuto en hub.log)

    def direccion(self) -> str:
        """La dirección registrada, o vacío."""
        return (self._store.setting(SETTING) or "").strip()

    def guardar(self, url: str) -> str | None:
        """Guarda la dirección que mandó la app. None si quedó; si no, el motivo."""
        problema = direccion_valida(url)
        if problema is None:
            self._store.set_setting(SETTING, url.strip())
        return problema

    def olvidar(self) -> None:
        self._store.set_setting(SETTING, "")

    def avisar(self, sigue_ahi: Callable[[], bool]) -> None:
        """Hay una orden nueva: en [espera] segundos, si [sigue_ahi]() (nadie la recogió), toca el timbre una vez."""
        if not self.direccion():
            return
        with self._lock:
            if self._armado:
                return
            self._armado = True

        def revisar():
            with self._lock:
                self._armado = False
            try:
                if sigue_ahi():
                    self.tocar()
            except Exception:   # el timbre nunca debe tumbar la cola de órdenes
                log.exception("no pude tocar el timbre")
        t = self._timer(self._espera, revisar)
        t.daemon = True
        t.start()

    def tocar(self) -> bool:
        """Toca ya (si hay dirección y no se tocó hace menos de [pausa]). True si el servidor de ntfy lo aceptó."""
        url = self.direccion()
        if not url:
            return False
        ahora = self._clock()
        with self._lock:
            if self._ultimo is not None and ahora - self._ultimo < self._pausa:
                return False
            self._ultimo = ahora
        try:
            code = self._post(url, AVISO)
        except Exception as e:
            self._anotar_fallo(f"{type(e).__name__}")
            return False
        if not 200 <= int(code) < 300:
            self._anotar_fallo(f"respondió {code}")
            return False
        return True

    def _anotar_fallo(self, que: str) -> None:
        ahora = self._clock()
        if self._fallo is None or ahora - self._fallo > 60:
            self._fallo = ahora
            log.warning("El timbre de ntfy no sonó (%s); la orden llega cuando el teléfono pregunte", que)


def _post(url: str, body: bytes) -> int:
    import httpx
    return httpx.post(url, content=body, timeout=5.0, headers={"Content-Type": "text/plain"}).status_code


log = logging.getLogger("aurora.timbre")
