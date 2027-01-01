from tests.prompt_text import system_text
import threading

from fastapi.testclient import TestClient

from aurora.agent import Agent
from aurora.tools import build_tools
from aurora.api import create_app
from aurora.calendar import FakeCalendar
from aurora.config import Config
from aurora.inbox import Inbox
from aurora.outbox import Outbox
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.store import Store
from tests.test_agent import FakeClient, text, tool


NOON = __import__('datetime').datetime(2026, 12, 15, 12, 0)


def make(tmp_path, client, report=None, wait=0.3):
    cfg, outbox = Config(), Outbox()
    inbox = Inbox(cfg)
    gate = ReplyGate(lambda c, t: outbox.push({"type": "reply", "chat": c, "text": t}))
    sched = Scheduler(Store(str(tmp_path / "a.db")), lambda r, done: None)
    agent = Agent(client, build_tools(sched, inbox, FakeCalendar(), gate), cfg)
    if report is not None:  # simula al teléfono respondiendo poco después
        orig = outbox.push
        def push(cmd):
            cid = orig(cmd)
            threading.Timer(0.05, lambda: outbox.report(cid, *report)).start()
            return cid
        outbox.push = push
    return TestClient(create_app(agent, inbox, gate, outbox, result_timeout=wait, now=lambda: NOON))


def test_post_notification_unread(tmp_path):
    c = make(tmp_path, FakeClient())
    r = c.post("/notifications", json={"app": "wa", "chat": "Mamá", "text": "hola", "key": "1", "ts": "2026-12-08T08:00:00"})
    assert r.json() == {"accepted": True}


def test_commands_returns_reply_after_confirm(tmp_path):
    client = FakeClient(tool("draft_reply", chat="Mamá", text="Llego tarde"), text("¿La envío?"))
    c = make(tmp_path, client, wait=1.0)
    c.post("/utterance", json={"text": "dile a mamá que llego tarde"})
    assert c.get("/commands").json() == []          # aún sin confirmar
    got, stop = [], threading.Event()
    def phone():                                    # el teléfono consulta mientras el hub espera el acuse
        while not stop.is_set() and not got:
            got.extend(c.get("/commands").json())
            stop.wait(0.02)
    t = threading.Thread(target=phone); t.start()
    c.post("/utterance", json={"text": "sí"})
    stop.set(); t.join()
    assert [(g["type"], g["chat"], g["text"]) for g in got] == [("reply", "Mamá", "Llego tarde")]
    assert got[0]["id"]
    assert c.get("/commands").json() == []          # se entrega una sola vez


def test_confirmed_reply_the_phone_never_collected_is_withdrawn(tmp_path):
    client = FakeClient(tool("draft_reply", chat="Mamá", text="Llego tarde"), text("¿La envío?"))
    c = make(tmp_path, client, wait=0.05)
    c.post("/utterance", json={"text": "dile a mamá que llego tarde"})
    r = c.post("/utterance", json={"text": "sí"}).json()["reply"]
    assert "no confirmó" in r
    assert c.get("/commands").json() == []          # ya dijo que no pudo: no se envía tarde


def _draft_then_yes(c):
    c.post("/utterance", json={"text": "dile a mamá que llego tarde"})
    return c.post("/utterance", json={"text": "sí"}).json()["reply"]


def test_confirm_says_sent_only_when_phone_confirms(tmp_path):
    client = FakeClient(tool("draft_reply", chat="Mamá", text="Llego tarde"), text("¿La envío?"))
    c = make(tmp_path, client, report=(True, "ok"))
    assert "Enviado" in _draft_then_yes(c)


def test_confirm_reports_phone_failure_honestly(tmp_path):
    client = FakeClient(tool("draft_reply", chat="Mamá", text="Llego tarde"), text("¿La envío?"))
    c = make(tmp_path, client, report=(False, "no hay notificación reciente de ese chat"))
    reply = _draft_then_yes(c)
    assert "No pude enviarlo" in reply and "no hay notificación reciente" in reply
    assert "Enviado" not in reply


def test_confirm_without_phone_answer_does_not_claim_sent(tmp_path):
    client = FakeClient(tool("draft_reply", chat="Mamá", text="Llego tarde"), text("¿La envío?"))
    c = make(tmp_path, client)  # nadie reporta
    reply = _draft_then_yes(c)
    assert "no confirmó" in reply and "Enviado" not in reply


def test_results_endpoint_requires_token_and_records(tmp_path):
    ob = Outbox()
    cid = ob.push({"type": "reply", "chat": "a", "text": "b"})
    cfg = Config()
    app = create_app(Agent(FakeClient(), [], cfg), Inbox(cfg), ReplyGate(lambda c, t: None), ob, token="t", result_timeout=0.1)
    c = TestClient(app)
    assert c.post("/results", json={"id": cid, "ok": True, "detail": "ok"}).status_code == 401
    r = c.post("/results", json={"id": cid, "ok": True, "detail": "ok"}, headers={"Authorization": "Bearer t"})
    assert r.status_code == 200 and ob.wait(cid, 0.1) == (True, "ok")


def test_decline_sends_nothing(tmp_path):
    client = FakeClient(tool("draft_reply", chat="Mamá", text="x"), text("¿La envío?"))
    c = make(tmp_path, client)
    c.post("/utterance", json={"text": "dile a mamá x"})
    r = c.post("/utterance", json={"text": "no"})
    assert "Cancelado" in r.json()["reply"]
    assert c.get("/commands").json() == []


def test_requests_without_token_rejected(tmp_path):
    from aurora.api import create_app as ca
    cfg, commands = Config(), Outbox()
    inbox = Inbox(cfg)
    gate = ReplyGate(lambda c, t: None)
    agent = Agent(FakeClient(), [], cfg)
    c = TestClient(ca(agent, inbox, gate, commands, token="s3cret"))
    assert c.post("/utterance", json={"text": "sí"}).status_code == 401
    assert c.get("/commands").status_code == 401
    assert c.get("/commands", headers={"Authorization": "Bearer s3cret"}).status_code == 200


def test_ping_checks_the_token(tmp_path):
    cfg = Config()
    app = create_app(Agent(FakeClient(), [], cfg), Inbox(cfg), ReplyGate(lambda c, t: None), Outbox(), token="t")
    c = TestClient(app)
    assert c.get("/ping").status_code == 401
    assert c.get("/ping", headers={"Authorization": "Bearer t"}).json() == {"ok": True}


def test_utterance_reports_awaiting_after_draft_and_clears_after_answer(tmp_path):
    client = FakeClient(tool("draft_reply", chat="Mamá", text="Llego tarde"), text("¿La envío?"))
    c = make(tmp_path, client, report=(True, "ok"))
    first = c.post("/utterance", json={"text": "dile a mamá que llego tarde"}).json()
    assert first["awaiting"] is True
    second = c.post("/utterance", json={"text": "sí"}).json()
    assert second["awaiting"] is False


def test_utterance_plain_chat_is_not_awaiting(tmp_path):
    c = make(tmp_path, FakeClient(text("Hola")))
    assert c.post("/utterance", json={"text": "hola"}).json() == {"reply": "Hola", "awaiting": False}


def test_voice_flag_asks_for_spoken_style(tmp_path):
    client = FakeClient(text("a"), text("b"))
    c = make(tmp_path, client)
    c.post("/utterance", json={"text": "hola", "voice": True})
    c.post("/utterance", json={"text": "hola"})
    assert "voz alta" in system_text(client.calls[0]).lower() and "sin listas" in system_text(client.calls[0]).lower()
    assert "voz alta" not in system_text(client.calls[1]).lower()


def test_other_topic_after_draft_is_answered_and_draft_dropped(tmp_path):
    client = FakeClient(tool("draft_reply", chat="Mamá", text="x"), text("¿La envío?"), text("No tienes notificaciones."))
    c = make(tmp_path, client)
    c.post("/utterance", json={"text": "dile a mamá x"})
    r = c.post("/utterance", json={"text": "qué notificaciones tengo"}).json()
    assert "Lo anterior lo descarté." in r["reply"] and "No tienes notificaciones." in r["reply"]
    assert r["awaiting"] is False and c.get("/commands").json() == []


def test_question_from_aurora_keeps_the_mic_open(tmp_path):
    c = make(tmp_path, FakeClient(text("Qué buen plan. ¿Te lo agendo?"), text("Listo.")))
    assert c.post("/utterance", json={"text": "mañana voy al dentista", "voice": True}).json()["awaiting"] is True
    assert c.post("/utterance", json={"text": "sí", "voice": True}).json()["awaiting"] is False


def test_briefing_endpoint_speaks_a_summary_and_is_not_awaiting(tmp_path):
    c = make(tmp_path, FakeClient(text("Buenos días. Hoy no tienes nada pendiente.")))
    r = c.post("/briefing").json()
    assert r == {"reply": "Buenos días. Hoy no tienes nada pendiente.", "awaiting": False}


def test_agent_learns_how_a_draft_ended(tmp_path):
    client = FakeClient(tool("draft_reply", chat="Mamá", text="Llego tarde"), text("¿La envío?"), text("De nada."))
    c = make(tmp_path, client, report=(True, "ok"))
    c.post("/utterance", json={"text": "dile a mamá que llego tarde"})
    c.post("/utterance", json={"text": "sí"})
    c.post("/utterance", json={"text": "gracias"})
    texts = [m["content"] for m in client.calls[-1]["messages"] if isinstance(m["content"], str)]
    assert "Enviado." in texts


def test_call_needs_the_users_yes_and_reports_the_phones_answer(tmp_path):
    from aurora.phone_tools import phone_tools
    client = FakeClient(tool("call", contact="Rosa"), text("¿Llamo a Rosa?"))
    cfg, outbox = Config(), Outbox()
    gate = ReplyGate(lambda c, t: outbox.push({"type": "reply", "chat": c, "text": t}))
    orig = outbox.push
    def push(cmd):
        cid = orig(cmd)
        threading.Timer(0.05, lambda: outbox.report(cid, True, "ok")).start()
        return cid
    outbox.push = push
    tools = build_tools(Scheduler(Store(str(tmp_path / "a.db")), lambda r, done: None), Inbox(cfg), FakeCalendar(), gate) + phone_tools(outbox, gate, wait=0.3)
    c = TestClient(create_app(Agent(client, tools, cfg), Inbox(cfg), gate, outbox, result_timeout=0.3))
    first = c.post("/utterance", json={"text": "llama a Rosa", "voice": True}).json()
    assert first["awaiting"] is True and outbox.pop_all() == []
    second = c.post("/utterance", json={"text": "sí"}).json()
    assert second["reply"] == "Llamando a Rosa." and second["awaiting"] is False


def make_with_phone(tmp_path, client):
    from aurora.phone_tools import phone_tools
    cfg, outbox = Config(), Outbox()
    gate = ReplyGate(lambda c, t: outbox.push({"type": "reply", "chat": c, "text": t}))
    tools = build_tools(Scheduler(Store(str(tmp_path / "a.db")), lambda r, done: None), Inbox(cfg), FakeCalendar(), gate) + phone_tools(outbox, gate, wait=0.2)
    return TestClient(create_app(Agent(client, tools, cfg), Inbox(cfg), gate, outbox, result_timeout=0.2))


def test_unclear_reply_keeps_the_pending_action_and_asks_again(tmp_path):
    client = FakeClient(tool("call", contact="amorcito"), text("¿Llamo a amorcito?"))
    c = make_with_phone(tmp_path, client)
    c.post("/utterance", json={"text": "háblale a amorcito", "voice": True})
    r = c.post("/utterance", json={"text": "café", "voice": True}).json()
    assert "No te entendí" in r["reply"] and "¿Llamo a amorcito?" in r["reply"] and r["awaiting"] is True
    assert len(client.calls) == 2                    # no se le preguntó al modelo: nadie inventa nada
    assert c.get("/commands").json() == []


def test_dropping_a_draft_tells_the_model_nothing_was_done(tmp_path):
    client = FakeClient(tool("call", contact="amorcito"), text("¿Llamo a amorcito?"), text("No sé quién es."))
    c = make_with_phone(tmp_path, client)
    c.post("/utterance", json={"text": "háblale a amorcito", "voice": True})
    c.post("/utterance", json={"text": "quién es amorcito", "voice": True})
    seen = str(client.calls[-1]["messages"])
    assert "NO se hizo" in seen                       # el modelo sabe que la llamada quedó sin hacer


def test_wake_word_is_stripped_from_the_utterance(tmp_path):
    client = FakeClient(text("Hola."))
    c = make(tmp_path, client)
    c.post("/utterance", json={"text": "Aurora, qué hora es"})
    assert client.calls[0]["messages"][-1]["content"] == "qué hora es"


def test_strip_wake_keeps_a_lone_name():
    from aurora.api import strip_wake
    assert strip_wake("Aurora") == "Aurora" and strip_wake("aurora, dime la hora") == "dime la hora"
    assert strip_wake("Auroras boreales") == "Auroras boreales"


def test_aurora_knows_which_model_runs_her_and_cleans_reminder_text_rules(tmp_path):
    client = FakeClient(text("Soy Aurora."))
    c = make(tmp_path, client)
    c.post("/utterance", json={"text": "qué versión eres"})
    system = system_text(client.calls[0])
    assert "claude-haiku-5-5" in system and "texto limpio" in system


def test_strip_wake_keeps_aurora_boreal():
    from aurora.api import strip_wake
    assert strip_wake("Aurora boreal qué es") == "Aurora boreal qué es"
    assert strip_wake("aurora austral") == "aurora austral"


def test_dialer_only_is_reported_honestly_and_not_learned(tmp_path):
    from aurora.phone_tools import phone_tools
    from aurora.learning import Habits
    store = Store(str(tmp_path / "h.db"))
    habits = Habits(store)
    cfg, outbox = Config(), Outbox()
    gate = ReplyGate(lambda c, t: outbox.push({"type": "reply", "chat": c, "text": t}))
    orig = outbox.push
    def push(cmd):
        cid = orig(cmd)
        threading.Timer(0.05, lambda: outbox.report(cid, True, "ok, abrí el marcador: toca llamar|nombre=Rosa Pérez")).start()
        return cid
    outbox.push = push
    tools = build_tools(Scheduler(store, lambda r, done: None), Inbox(cfg), FakeCalendar(), gate) + phone_tools(outbox, gate, wait=0.3, habits=habits)
    client = FakeClient(tool("call", contact="amorcito"), text("¿Llamo a amorcito?"), tool("call", contact="amorcito"), text("¿Llamo a amorcito?"))
    c = TestClient(create_app(Agent(client, tools, cfg), Inbox(cfg), gate, outbox, result_timeout=0.5))
    for _ in range(2):
        c.post("/utterance", json={"text": "llama a amorcito", "voice": True})
        r = c.post("/utterance", json={"text": "sí"}).json()["reply"]
        assert r == "Abrí el marcador: toca llamar."      # no «Llamando a…»: la llamada aún no suena
    assert store.habits() == []                            # una llamada sin hacer no enseña nada


def test_briefing_never_proposes_because_it_reads_third_party_text_unasked(tmp_path):
    client = FakeClient(tool("draft_reply", chat="Mamá", text="Ya voy"), text("¿Le contesto a mamá?"))
    c = make(tmp_path, client)
    assert c.post("/briefing").json()["awaiting"] is False   # 0.35: el resumen solo consulta


def test_a_request_while_another_is_stuck_answers_busy_instead_of_queuing(tmp_path):
    release = threading.Event()
    class Slow(FakeClient):
        def _create(self, **kw):
            release.wait(2)
            return text("Listo.")
    cfg, outbox = Config(), Outbox()
    gate = ReplyGate(lambda c, t: None)
    agent = Agent(Slow(), [], cfg)
    c = TestClient(create_app(agent, Inbox(cfg), gate, outbox, busy_wait=0.1))
    t = threading.Thread(target=lambda: c.post("/utterance", json={"text": "uno"})); t.start()
    import time; time.sleep(0.05)
    r = c.post("/utterance", json={"text": "dos"}).json()
    release.set(); t.join()
    assert "Sigo con lo anterior" in r["reply"]
    assert c.post("/utterance", json={"text": "tres"}).json()["reply"] == "Listo."   # el candado se soltó


def test_notification_sync_and_seen_endpoints_feed_the_tool(tmp_path):
    cfg = Config()
    inbox = Inbox(cfg)
    gate = ReplyGate(lambda c, t: None)
    tools = {t.name: t for t in build_tools(Scheduler(Store(str(tmp_path / "s.db")), lambda r, done: None), inbox, FakeCalendar(), gate)}
    c = TestClient(create_app(Agent(FakeClient(), [], cfg), inbox, gate, Outbox()))
    from datetime import datetime
    now = datetime.now().replace(microsecond=0).isoformat()
    item = lambda k, chat: {"app": "wa", "chat": chat, "text": "hola", "key": k, "ts": now}
    assert c.post("/notifications/sync", json={"items": [item("a", "Mamá"), item("b", "Rosa")]}).json() == {"active": 2}
    assert c.post("/notifications/seen", json={"key": "a"}).json() == {"seen": True}
    out = tools["read_notifications"].fn()
    assert "Rosa" in out and "Mamá" not in out
    assert "Mamá" in tools["read_notifications"].fn(incluir_vistas=True)
