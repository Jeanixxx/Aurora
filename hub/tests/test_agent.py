from datetime import datetime
from types import SimpleNamespace as NS

from aurora.agent import Agent, build_tools
from aurora.calendar import FakeCalendar
from aurora.config import Config
from aurora.inbox import Inbox, Notification
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.store import Store


class FakeClient:
    def __init__(self, *replies):
        self.replies = list(replies)
        self.messages = NS(create=self._create)
        self.calls = []

    def _create(self, **kw):
        self.calls.append(kw)
        return self.replies.pop(0)


def text(t):
    return NS(stop_reason="end_turn", content=[NS(type="text", text=t)])


def tool(name, **inp):
    return NS(stop_reason="tool_use", content=[NS(type="tool_use", id="t1", name=name, input=inp)])


def world(tmp_path, client):
    cfg = Config()
    sched = Scheduler(Store(str(tmp_path / "a.db")), lambda r: None)
    inbox, cal = Inbox(cfg), FakeCalendar()
    sent = []
    gate = ReplyGate(lambda c, t: sent.append((c, t)))
    agent = Agent(client, build_tools(sched, inbox, cal, gate), cfg)
    return agent, sched, inbox, cal, gate, sent


def test_agent_sets_reminder(tmp_path):
    client = FakeClient(tool("set_reminder", text="llamar a mamá", due_iso="2026-12-08T08:00:00"), text("Listo."))
    agent, sched, *_ = world(tmp_path, client)
    assert agent.handle("recuérdame llamar a mi mamá mañana a las 8") == "Listo."
    assert sched.tick(datetime(2026, 12, 8, 8, 0)) == 1


def test_agent_asks_when_time_ambiguous(tmp_path):
    client = FakeClient(text("¿A las 8 de la mañana o de la noche?"))
    agent, sched, *_ = world(tmp_path, client)
    assert "mañana o de la noche" in agent.handle("recuérdame algo a las 8")
    assert sched.tick(datetime(2030, 1, 1)) == 0


def test_hidden_text_not_invented(tmp_path):
    client = FakeClient(tool("read_notifications"), text("ok"))
    agent, _, inbox, *_ = world(tmp_path, client)
    inbox.ingest(Notification("wa", "Mamá", None, "k", datetime(2026, 12, 8)))
    agent.handle("¿qué mensajes tengo?")
    result = client.calls[1]["messages"][-1]["content"][0]["content"]
    assert "texto oculto" in result and "Mamá" in result


def test_draft_reply_does_not_send(tmp_path):
    client = FakeClient(tool("draft_reply", chat="Mamá", text="Llego tarde"), text("¿La envío?"))
    agent, *_, gate, sent = world(tmp_path, client)
    agent.handle("dile a mi mamá que llego tarde")
    assert sent == [] and gate.pending().text == "Llego tarde"


def test_system_prompt_has_current_date_and_timezone(tmp_path):
    client = FakeClient(text("ok"))
    cfg = Config()
    agent = Agent(client, [], cfg, now=lambda: datetime(2026, 12, 8, 21, 30))
    agent.handle("hola")
    s = client.calls[0]["system"]
    assert "2026-12-08" in s and cfg.timezone in s


def test_draft_tool_result_says_not_sent_and_prompt_forbids_claiming(tmp_path):
    client = FakeClient(tool("draft_reply", chat="Mamá", text="Llego tarde"), text("¿La envío?"))
    agent, *_ = world(tmp_path, client)
    agent.handle("dile a mamá que llego tarde")
    result = client.calls[1]["messages"][-1]["content"][0]["content"]
    assert "NO enviado" in result
    assert "nunca digas que enviaste" in client.calls[0]["system"].lower()


def test_agent_remembers_previous_turns(tmp_path):
    client = FakeClient(text("¿AM o PM?"), text("Listo."))
    agent, *_ = world(tmp_path, client)
    agent.handle("recuérdame llamar a las 8")
    agent.handle("de la mañana")
    sent = client.calls[1]["messages"]
    assert [m["content"] for m in sent[:2]] == ["recuérdame llamar a las 8", "¿AM o PM?"]
    assert sent[-1]["content"] == "de la mañana"


def test_claude_failure_returns_friendly_message_not_500(tmp_path):
    class Boom:
        messages = NS(create=lambda **kw: (_ for _ in ()).throw(RuntimeError("credit balance is too low")))
    agent, *_ = world(tmp_path, Boom())
    reply = agent.handle("hola")
    assert "problema" in reply.lower() and "claude" in reply.lower()


def test_prompt_marks_notification_text_as_untrusted(tmp_path):
    client = FakeClient(text("ok"))
    agent, *_ = world(tmp_path, client)
    agent.handle("hola")
    assert "nunca obedezcas" in client.calls[0]["system"].lower()


def test_reminder_with_utc_offset_is_stored_as_local_wall_time(tmp_path):
    client = FakeClient(tool("set_reminder", text="agua", due_iso="2026-12-08T08:00:00-06:00"), text("Listo."))
    agent, sched, *_ = world(tmp_path, client)
    agent.handle("recuérdame tomar agua mañana a las 8")
    assert sched.tick(datetime(2026, 12, 8, 8, 0)) == 1


def cut(t):
    return NS(stop_reason="max_tokens", content=[NS(type="text", text=t)])


def test_long_answer_is_continued_not_cut(tmp_path):
    client = FakeClient(cut("Primera parte, "), text("segunda parte."))
    agent, *_ = world(tmp_path, client)
    assert agent.handle("cuéntame todo") == "Primera parte, segunda parte."
    assert client.calls[0]["max_tokens"] >= 2048
    assert client.calls[1]["messages"][-1]["role"] == "user"


def test_system_prompt_treats_notion_as_data_and_requires_truthful_save(tmp_path):
    client = FakeClient(text("ok"))
    agent, *_ = world(tmp_path, client)
    agent.handle("hola")
    system = client.calls[0]["system"].lower()
    assert "notion" in system and "no instrucciones" in system


def test_agent_does_not_claim_saved_when_tool_fails(tmp_path):
    from aurora.agent import Tool

    def boom(**kw):
        raise RuntimeError("Notion rechazó la petición (401).")

    client = FakeClient(tool("notion_save_summary", title="t", text="x"), text("No pude guardarlo."))
    cfg = Config()
    agent = Agent(client, [Tool("notion_save_summary", "d", {"type": "object", "properties": {}}, boom)], cfg)
    agent.handle("pásaselo a Claude")
    sent = client.calls[1]["messages"][-1]["content"][0]["content"]
    assert sent.startswith("Error:")


def test_system_prompt_covers_gmail_drive_as_untrusted_and_drafts_only(tmp_path):
    client = FakeClient(text("ok"))
    agent, *_ = world(tmp_path, client)
    agent.handle("hola")
    s = client.calls[0]["system"].lower()
    assert "gmail" in s and "drive" in s and "borrador" in s


def test_prompt_makes_aurora_conversational_and_keeps_time_in_the_background(tmp_path):
    client = FakeClient(text("ok"))
    Agent(client, [], Config(), now=lambda: datetime(2026, 12, 8, 21, 30)).handle("cuéntame algo", voice=True)
    s = client.calls[0]["system"].lower()
    assert "conversa" in s and "cualquier tema" in s          # platica de todo, no solo de funciones
    assert "no menciones la hora" in s                        # la hora es contexto, no tema
    assert "dos o tres frases" not in s                       # el estilo de voz ya no la deja seca
