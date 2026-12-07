from aurora.voice import VoiceLoop


class Wake:
    def __init__(self, hits): self.hits = list(hits)
    def detect(self, chunk): return self.hits.pop(0)


class Stt:
    def transcribe(self, audio): return "¿qué recordatorios tengo?"


class Tts:
    def __init__(self): self.said = []
    def speak(self, text): self.said.append(text)


class FakeAgent:
    def __init__(self): self.calls = []
    def handle(self, u): self.calls.append(u); return "Ninguno."


def mic(chunks):
    it = iter(chunks)
    return lambda: next(it)


def test_voice_loop_wake_then_answer():
    tts, agent = Tts(), FakeAgent()
    VoiceLoop(Wake([True]), Stt(), tts, agent.handle, mic([b"w", b"cmd"])).run_once()
    assert agent.calls == ["¿qué recordatorios tengo?"] and tts.said == ["Ninguno."]


def test_no_wake_no_agent_call():
    tts, agent = Tts(), FakeAgent()
    VoiceLoop(Wake([False]), Stt(), tts, agent.handle, mic([b"w"])).run_once()
    assert agent.calls == [] and tts.said == []
