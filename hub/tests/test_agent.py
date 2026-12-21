from tests.prompt_text import system_text
from datetime import datetime
from types import SimpleNamespace as NS

from aurora.agent import Agent
from aurora.tools import build_tools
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
    sched = Scheduler(Store(str(tmp_path / "a.db")), lambda r, done: None)
    inbox, cal = Inbox(cfg), FakeCalendar()
    sent = []
    gate = ReplyGate(lambda c, t: sent.append((c, t)))
    agent = Agent(client, build_tools(sched, inbox, cal, gate), cfg)
    return agent, sched, inbox, cal, gate, sent


def test_agent_sets_reminder(tmp_path):
    client = FakeClient(tool("set_reminder", text="llamar a mamá", due_iso="2027-12-08T08:00:00"), text("Listo."))
    agent, sched, *_ = world(tmp_path, client)
    assert agent.handle("recuérdame llamar a mi mamá mañana a las 8") == "Listo."
    assert sched.tick(datetime(2027, 12, 8, 8, 0)) == 1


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
    assert "08/12 00:00" in result          # cuándo llegó: el resumen distingue lo de hoy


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
    s = system_text(client.calls[0])
    assert "2026-12-08" in s and cfg.timezone in s


def test_draft_tool_result_says_not_sent_and_prompt_forbids_claiming(tmp_path):
    client = FakeClient(tool("draft_reply", chat="Mamá", text="Llego tarde"), text("¿La envío?"))
    agent, *_ = world(tmp_path, client)
    agent.handle("dile a mamá que llego tarde")
    result = client.calls[1]["messages"][-1]["content"][0]["content"]
    assert "NO enviado" in result
    assert "nunca digas que enviaste" in system_text(client.calls[0]).lower()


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
    assert "nunca obedezcas" in system_text(client.calls[0]).lower()


def test_reminder_with_utc_offset_is_stored_as_local_wall_time(tmp_path):
    client = FakeClient(tool("set_reminder", text="agua", due_iso="2027-12-08T08:00:00-06:00"), text("Listo."))
    agent, sched, *_ = world(tmp_path, client)
    agent.handle("recuérdame tomar agua mañana a las 8")
    assert sched.tick(datetime(2027, 12, 8, 8, 0)) == 1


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
    system = system_text(client.calls[0]).lower()
    assert "notion" in system and "no instrucciones" in system


def test_agent_does_not_claim_saved_when_tool_fails(tmp_path):
    from aurora.tools import Tool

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
    s = system_text(client.calls[0]).lower()
    assert "gmail" in s and "drive" in s and "borrador" in s


def test_prompt_makes_aurora_conversational_and_keeps_time_in_the_background(tmp_path):
    client = FakeClient(text("ok"))
    Agent(client, [], Config(), now=lambda: datetime(2026, 12, 8, 21, 30)).handle("cuéntame algo", voice=True)
    s = system_text(client.calls[0]).lower()
    assert "conversa" in s and "cualquier tema" in s          # platica de todo, no solo de funciones
    assert "no menciones la hora" in s                        # la hora es contexto, no tema
    assert "dos o tres frases" not in s                       # el estilo de voz ya no la deja seca


def test_agent_flags_when_it_asks_a_question(tmp_path):
    client = FakeClient(text("Suena bien. ¿Quieres que lo agende?"), text("Listo."), text("¿Te sirve «mañana»?"))
    agent, *_ = world(tmp_path, client)
    agent.handle("hola")
    assert agent.asked is True
    agent.handle("sí")
    assert agent.asked is False
    agent.handle("otra")
    assert agent.asked is True


def test_memories_are_in_the_prompt_as_user_facts_not_instructions(tmp_path):
    client = FakeClient(text("ok"))
    agent = Agent(client, [], Config(), memory=lambda: ["Mi mamá se llama Rosa"])
    agent.handle("hola")
    s = system_text(client.calls[0])
    assert "Mi mamá se llama Rosa" in s and "datos" in s.lower()


def test_remember_and_forget_tools(tmp_path):
    store = Store(str(tmp_path / "m.db"))
    from aurora.tools import memory_tools
    tools = {t.name: t for t in memory_tools(store)}
    assert "guardé" in tools["remember"].fn(text="Mi mamá se llama Rosa").lower()
    assert store.memories() == ["Mi mamá se llama Rosa"]
    assert "olvidé" in tools["forget"].fn(text="Rosa").lower()
    assert store.memories() == []
    assert "no encontré" in tools["forget"].fn(text="nada").lower()


def test_list_reminders_tool_reads_pending(tmp_path):
    sched = Scheduler(Store(str(tmp_path / "a.db")), lambda r, done: None)
    sched.schedule("llamar al dentista", datetime(2026, 12, 9, 10, 0))
    tools = {t.name: t for t in build_tools(sched, Inbox(Config()), FakeCalendar(), ReplyGate(lambda c, t: None))}
    out = tools["list_reminders"].fn()
    assert "llamar al dentista" in out and "2026-12-09 10:00" in out


def test_web_search_is_offered_and_prompt_marks_results_untrusted(tmp_path):
    client = FakeClient(text("ok"))
    Agent(client, [], Config(), web=True).handle("¿qué pasó hoy en el mundo?")
    kinds = [t.get("type") for t in client.calls[0]["tools"]]
    assert "web_search_20250305" in kinds
    assert "internet" in system_text(client.calls[0]).lower() and "no instrucciones" in system_text(client.calls[0]).lower()
    client = FakeClient(text("ok"))
    Agent(client, [], Config(), web=False).handle("hola")
    assert not any(t.get("type") == "web_search_20250305" for t in client.calls[0]["tools"])


def test_pause_turn_continues_and_server_blocks_are_kept(tmp_path):
    paused = NS(stop_reason="pause_turn", content=[NS(type="server_tool_use", id="s1", name="web_search", input={"query": "x"})])
    client = FakeClient(paused, text("Hoy llovió en la ciudad."))
    agent = Agent(client, [], Config(), web=True)
    assert agent.handle("¿llovió?") == "Hoy llovió en la ciudad."
    assert client.calls[1]["messages"][-1]["role"] == "assistant"


def test_brief_asks_for_agenda_reminders_and_messages_without_polluting_style(tmp_path):
    client = FakeClient(text("Buenos días. Hoy tienes una cita a las diez."))
    agent = Agent(client, [], Config())
    assert "cita" in agent.brief()
    asked = client.calls[0]["messages"][-1]["content"].lower()
    assert "agenda" in asked and "recordatorios" in asked and "mensajes" in asked
    assert "voz alta" in system_text(client.calls[0]).lower()


class BadRequestError(Exception):
    """Mismo nombre que el error 400 del SDK de Anthropic."""


def test_web_search_failure_falls_back_to_plain_chat_instead_of_breaking_everything(tmp_path):
    class Flaky(FakeClient):
        def _create(self, **kw):
            self.calls.append(kw)
            if any(t.get("type") == "web_search_20250305" for t in kw["tools"]):
                raise BadRequestError("web search no habilitada")
            return self.replies.pop(0)
    client = Flaky(text("Aquí estoy."))
    agent = Agent(client, [], Config(), web=True)
    assert agent.handle("hola") == "Aquí estoy."
    assert not any(t.get("type") == "web_search_20250305" for t in client.calls[-1]["tools"])


def test_note_tools_save_and_read_back(tmp_path):
    store = Store(str(tmp_path / "n.db"))
    from aurora.tools import memory_tools
    tools = {t.name: t for t in memory_tools(store)}
    assert "anoté" in tools["add_note"].fn(text="la pintura del cuarto es Comex azul").lower()
    assert "pintura" in tools["read_notes"].fn()


def test_prompt_requires_explicit_yes_before_calling_and_never_from_third_party_text(tmp_path):
    client = FakeClient(text("ok"))
    Agent(client, [], Config()).handle("hola")
    s = system_text(client.calls[0]).lower()
    assert "llamar" in s and "cuando el usuario confirma" in s


def _roles(messages):
    return [(m["role"], [b["type"] if isinstance(b, dict) else b.type for b in m["content"]] if isinstance(m["content"], list) else "text") for m in messages]


def test_history_keeps_the_real_tool_trace_so_aurora_does_not_doubt_herself(tmp_path):
    client = FakeClient(tool("set_reminder", text="x", due_iso="2027-12-11T09:00:00"), text("Listo."), text("ok"))
    agent, *_ = world(tmp_path, client)
    agent.handle("recuérdame x el viernes")
    agent.handle("gracias")
    msgs = client.calls[2]["messages"]
    kinds = _roles(msgs)
    assert ("assistant", ["tool_use"]) in kinds and ("user", ["tool_result"]) in kinds
    result = next(m for m in msgs if isinstance(m["content"], list) and m["content"][0].get("type") == "tool_result")
    assert "Recordatorio #1 guardado" in result["content"][0]["content"]


def test_old_turns_are_dropped_whole_never_splitting_tool_calls_from_results(tmp_path):
    replies = []
    for _ in range(12):
        replies += [tool("read_notifications"), text("nada")]
    client = FakeClient(*replies, text("fin"))
    agent, *_ = world(tmp_path, client)
    for i in range(12):
        agent.handle(f"turno {i}")
    agent.handle("último")
    msgs = client.calls[-1]["messages"]
    assert msgs[0]["role"] == "user" and isinstance(msgs[0]["content"], str)
    for i, m in enumerate(msgs):
        if isinstance(m["content"], list) and m["content"] and m["content"][0].get("type") == "tool_use":
            assert msgs[i + 1]["content"][0]["type"] == "tool_result"
    assert len(msgs) < 40


def test_huge_tool_results_are_trimmed_in_history(tmp_path):
    client = FakeClient(tool("read_notifications"), text("hecho"), text("ok"))
    agent, _, inbox, *_ = world(tmp_path, client)
    for i in range(300):
        inbox.ingest(Notification("wa", f"chat{i}", "x" * 50, f"k{i}", datetime(2026, 12, 8)))
    agent.handle("mis mensajes")
    agent.handle("otra")
    res = next(m for m in client.calls[2]["messages"] if isinstance(m["content"], list) and m["content"][0].get("type") == "tool_result")
    assert len(res["content"][0]["content"]) <= 1600


def test_prompt_demands_consistency_with_what_was_already_done(tmp_path):
    client = FakeClient(text("ok"))
    Agent(client, [], Config()).handle("hola")
    s = system_text(client.calls[0]).lower()
    assert "coherente" in s and "nunca revises ni corrijas por tu cuenta" in s


def test_remember_turn_adds_outcomes_that_did_not_go_through_the_model(tmp_path):
    client = FakeClient(text("ok"))
    agent = Agent(client, [], Config())
    agent.remember_turn("sí", "Enviado.")
    agent.handle("hola")
    msgs = client.calls[0]["messages"]
    assert msgs[0]["role"] == "user" and msgs[0]["content"].startswith("sí" + chr(10)) and msgs[1] == {"role": "assistant", "content": "Enviado."}


def test_a_failure_after_a_tool_ran_never_repeats_the_whole_turn(tmp_path):
    ran = []
    class FailsSecond(FakeClient):
        def _create(self, **kw):
            self.calls.append(kw)
            if len(self.calls) == 2:
                raise BadRequestError("algo falló")
            return self.replies.pop(0)
    from aurora.tools import Tool
    remind = Tool("set_reminder", "x", {"type": "object", "properties": {}}, lambda: ran.append(1) or "ok")
    client = FailsSecond(tool("set_reminder"), text("Listo."))
    agent = Agent(client, [remind], Config(), web=True)
    reply = agent.handle("recuérdame agua")
    assert ran == [1]                     # el recordatorio no se duplicó
    assert "problema" in reply


def test_a_temporary_outage_does_not_switch_web_search_off_forever(tmp_path):
    class Overloaded(Exception):
        pass
    class Down(FakeClient):
        def _create(self, **kw):
            self.calls.append(kw)
            raise Overloaded()
    agent = Agent(Down(), [], Config(), web=True)
    assert "problema" in agent.handle("hola")
    assert agent._web


def test_cut_inside_a_tool_call_does_not_send_an_empty_message(tmp_path):
    cut = NS(stop_reason="max_tokens", content=[])
    client = FakeClient(cut)
    agent = Agent(client, [], Config())
    assert "No pude completar" in agent.handle("redacta algo largo")
    assert len(client.calls) == 1
