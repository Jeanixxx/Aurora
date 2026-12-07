from typing import Callable, Protocol


class WakeWord(Protocol):
    def detect(self, audio_chunk: bytes) -> bool: ...


class Stt(Protocol):
    def transcribe(self, audio: bytes) -> str: ...


class Tts(Protocol):
    def speak(self, text: str) -> None: ...


class VoiceLoop:
    """Espera la palabra "Aurora", transcribe la petición y habla la respuesta.

    `listen` devuelve el siguiente fragmento de audio (primero para la palabra
    de activación, luego para la petición). Los motores reales de STT/TTS y de
    detección de palabra se inyectan; ver docs del spec (pendiente de elegir).
    """

    def __init__(self, wake: WakeWord, stt: Stt, tts: Tts, ask: Callable[[str], str], listen: Callable[[], bytes]):
        self._wake, self._stt, self._tts, self._ask, self._listen = wake, stt, tts, ask, listen

    def run_once(self) -> None:
        if not self._wake.detect(self._listen()):
            return
        self._tts.speak(self._ask(self._stt.transcribe(self._listen())))
