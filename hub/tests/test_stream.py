import json
from types import SimpleNamespace as NS

from fastapi.testclient import TestClient

from aurora.agent import Agent
from aurora.api import create_app
from aurora.calendar import FakeCalendar
from aurora.config import Config
from aurora.inbox import Inbox
from aurora.outbox import Outbox
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.sentences import SentenceSplitter
from aurora.store import Store
from aurora.tools import build_tools


def test_splitter_cuts_on_sentence_ends():
    s = SentenceSplitter()
    out = s.feed("Hola, ¿cómo estás? Muy bien. Y tú")
    assert out == ["Hola, ¿cómo estás?"]
    assert s.flush() == "Muy bien. Y tú"
    assert s.flush() is None


def test_splitter_waits_for_the_space_after_the_period():
    s = SentenceSplitter()
    assert s.feed("Son las 3.") == []          # podría ser «3.30»: aún no se sabe
    assert s.feed("30 de la tarde. Listo") == ["Son las 3.30 de la tarde."]
    assert s.flush() == "Listo"


def test_splitter_does_not_leave_tiny_fragments():
    s = SentenceSplitter()
    assert s.feed("Sí. Claro que sí, te lo explico con calma. ") == ["Sí. Claro que sí, te lo explico con calma."]


class Stream:
    def __init__(self, chunks, final):
        self.text_stream, self._final = iter(chunks), final

    def __enter__(self): return self
    def __exit__(self, *a): return False
    def get_final_message(self): return self._final


class StreamClient:
    def __init__(self, *turns):
        self.turns = list(turns)
        self.messages = NS(stream=self._stream, create=self._boom)

    def _boom(self, **kw): raise AssertionError("con streaming no se debe usar create")

    def _stream(self, **kw):
        chunks, final = self.turns.pop(0)
        return Stream(chunks, final)


def final(t, stop="end_turn"):
    return NS(stop_reason=stop, content=[NS(type="text", text=t)])


def agent_for(tmp_path, client):
    cfg = Config()
    sched = Scheduler(Store(str(tmp_path / "a.db")), lambda r, done: None)
    gate = ReplyGate(lambda c, t: None)
    return Agent(client, build_tools(sched, Inbox(cfg), FakeCalendar(), gate), cfg), gate


def test_agent_streams_sentences_and_returns_the_full_reply(tmp_path):
    client = StreamClient((["Hola. ", "Qué gusto", " verte. ¿Te ayudo?"], final("Hola. Qué gusto verte. ¿Te ayudo?")))
    agent, _ = agent_for(tmp_path, client)
    got = []
    reply = agent.handle("hola", voice=True, on_text=got.append)
    assert got == ["Hola. Qué gusto verte.", "¿Te ayudo?"]
    assert reply == "Hola. Qué gusto verte. ¿Te ayudo?"
    assert agent.asked is True


def test_agent_without_on_text_still_uses_plain_create(tmp_path):
    from tests.test_agent import FakeClient, text
    agent, _ = agent_for(tmp_path, FakeClient(text("Listo.")))
    assert agent.handle("hola") == "Listo."


def make_api(tmp_path, client):
    agent, gate = agent_for(tmp_path, client)
    cfg, outbox = Config(), Outbox()
    return TestClient(create_app(agent, Inbox(cfg), gate, outbox, result_timeout=0.2))


def lines(resp):
    return [json.loads(l) for l in resp.text.splitlines() if l.strip()]


def test_stream_endpoint_sends_sentences_then_done(tmp_path):
    client = StreamClient((["Claro. Te lo cuento. ¿Quieres más?"], final("Claro. Te lo cuento. ¿Quieres más?")))
    c = make_api(tmp_path, client)
    r = c.post("/utterance/stream", json={"text": "cuéntame", "voice": True})
    assert r.status_code == 200
    ev = lines(r)
    assert [e["s"] for e in ev[:-1]] == ["Claro. Te lo cuento.", "¿Quieres más?"]
    assert ev[-1] == {"done": True, "reply": "Claro. Te lo cuento. ¿Quieres más?", "awaiting": True}


def test_stream_endpoint_reports_failure_as_a_done_event(tmp_path):
    class Boom:
        messages = NS(stream=lambda **kw: (_ for _ in ()).throw(RuntimeError("x")))
    c = make_api(tmp_path, Boom())
    ev = lines(c.post("/utterance/stream", json={"text": "hola", "voice": True}))
    assert ev[-1]["done"] is True and "problema" in ev[-1]["reply"] and ev[-1]["awaiting"] is False


def test_stream_requires_auth(tmp_path):
    agent, gate = agent_for(tmp_path, StreamClient())
    api = TestClient(create_app(agent, Inbox(Config()), gate, Outbox(), token="secreto-123"))
    assert api.post("/utterance/stream", json={"text": "hola"}).status_code == 401


def test_splitter_does_not_cut_common_abbreviations():
    s = SentenceSplitter()
    out = s.feed("El Sr. López llegó a las 3:30 p. m. con la Dra. Ruiz al hospital. Luego se fue. ")
    assert out[0] == "El Sr. López llegó a las 3:30 p. m. con la Dra. Ruiz al hospital."
    assert (out[1:] or [s.flush()]) == ["Luego se fue."]


def test_a_sentence_cut_by_length_is_completed_not_split_in_two(tmp_path):
    client = StreamClient(
        (["Primero esto. Luego va", "mos a"], final("Primero esto. Luego vamos a", stop="max_tokens")),
        ([" la tienda."], final(" la tienda.")),
    )
    agent, _ = agent_for(tmp_path, client)
    got = []
    reply = agent.handle("plan", voice=True, on_text=got.append)
    assert got == ["Primero esto. Luego vamos a la tienda."]   # nunca «Luego vamos a» suelto
    assert reply == "Primero esto. Luego vamos a la tienda."


def test_what_is_remembered_is_what_was_said_aloud(tmp_path):
    from tests.test_agent import tool
    client = StreamClient(
        (["Déjame revisar. "], NS(stop_reason="tool_use", content=[NS(type="text", text="Déjame revisar. "), *tool("read_notifications").content])),
        (["No tienes mensajes."], final("No tienes mensajes.")),
    )
    agent, _ = agent_for(tmp_path, client)
    got = []
    reply = agent.handle("¿mensajes?", voice=True, on_text=got.append)
    assert reply == "Déjame revisar. No tienes mensajes."
