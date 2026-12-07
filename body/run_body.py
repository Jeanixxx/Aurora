"""Cuerpo del cuarto: bucle de voz contra el hub. Los motores reales (palabra "Aurora",
STT, TTS) se conectan en `engines.py` cuando se elija el hardware. SIN VERIFICAR en hardware."""
import httpx

from aurora_body_engines import listen, make_stt, make_tts, make_wake  # por crear con el hardware

HUB = "http://hub.local:8765"


def ask(text: str) -> str:
    return httpx.post(f"{HUB}/utterance", json={"text": text}, timeout=30).json()["reply"]


if __name__ == "__main__":
    import sys
    sys.path.insert(0, "../hub")
    from aurora.voice import VoiceLoop

    loop = VoiceLoop(make_wake(), make_stt(), make_tts(), ask, listen)
    while True:
        loop.run_once()
