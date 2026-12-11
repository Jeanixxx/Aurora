"""Lo que Aurora pidió para ayudar mejor: agenda, bitácora, memoria de la conversación y todo a la vista."""
import json
import threading
from datetime import datetime, timedelta

import pytest

from aurora.agent import Agent
from aurora.config import Config
from aurora.journal import Journal
from aurora.outbox import Outbox
from aurora.phone_tools import phone_tools
from aurora.reply_gate import ReplyGate
from aurora.store import Store
from aurora.tools import Tool
from tests.test_agent import FakeClient, text, tool
from tests.test_phases import client

NOW = datetime(2026, 12, 11, 9, 0)


def test_journal_records_what_was_done_and_not_what_failed(tmp_path):
    journal = Journal(Store(str(tmp_path / "a.db")), now=lambda: NOW)
    tools = {t.name: t.fn for t in journal.watch([
        Tool("add_task", "", {}, lambda text: "Lo puse en tus pendientes."),
        Tool("complete_task", "", {}, lambda id: "No hay un pendiente #9."),
        Tool("list_tasks", "", {}, lambda: "#1 x"),
    ])}
    tools["add_task"](text="mandar el reporte")
    tools["complete_task"](id=9)
    tools["list_tasks"]()
    assert journal.recent() == ["11/12 09:00 Agregué el pendiente «mandar el reporte»"]
    assert "reporte" in journal.tools()[0].fn()


@pytest.mark.parametrize("reply,done", [("Listo, busqué música «x» en Spotify.", True), ("Spotify no está instalada en el teléfono; no abrí otra app.", False),
                                        ("Solo puedo poner música en Spotify.", False), ("Se lo pedí al teléfono, pero no confirmó.", False)])
def test_journal_never_claims_a_failed_phone_action(tmp_path, reply, done):
    journal = Journal(Store(str(tmp_path / "a.db")), now=lambda: NOW)
    journal.watch([Tool("play_music", "", {}, lambda query: reply)])[0].fn(query="x")
    assert bool(journal.recent()) is done


def test_confirmed_actions_reach_the_journal(tmp_path):
    c, store, *_ = client(tmp_path, FakeClient(tool("draft_reply", chat="Mamá", text="voy"), text("¿La envío?")), result_timeout=0.05)
    c.post("/utterance", json={"text": "dile a mamá que voy"})
    c.post("/utterance", json={"text": "sí"})
    assert any("Mamá" in t for t, _ in store.activity())


def test_agenda_is_read_from_the_phone(tmp_path):
    outbox = Outbox()
    orig = outbox.push

    def push(cmd, on_delivered=None):
        cid = orig(cmd, on_delivered)
        events = [{"title": "Junta", "start": "2026-12-11T10:00", "end": "2026-12-11T11:00", "where": "Planta"},
                  {"title": "Cumple", "start": "2026-12-12T00:00", "all_day": True}]
        threading.Timer(0.02, lambda: outbox.report(cid, True, json.dumps(events))).start()
        return cid

    outbox.push = push
    tools = {t.name: t.fn for t in phone_tools(outbox, ReplyGate(lambda a, b: None), wait=1, now=lambda: NOW)}
    out = tools["consultar_agenda"](dias="7")
    assert "11/12 10:00 Junta (Planta)" in out and "12/12 todo el día Cumple" in out


def test_conversation_survives_a_restart_but_not_for_days(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    Agent(FakeClient(text("Claro.")), [], Config(), history=store, now=lambda: NOW).handle("me llamo Juan")
    c = FakeClient(text("ok"))
    Agent(c, [], Config(), history=store, now=lambda: NOW + timedelta(hours=1)).handle("hola")
    assert c.calls[0]["messages"][0]["content"] == "me llamo Juan"
    c2 = FakeClient(text("ok"))
    Agent(c2, [], Config(), history=store, now=lambda: NOW + timedelta(days=3)).handle("hola")
    assert len(c2.calls[0]["messages"]) == 1


def test_forgetting_everything_also_forgets_the_conversation(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    store.set_setting("conversation", "{}")
    store.add_activity("x", NOW)
    store.forget_everything()
    assert store.setting("conversation") == "" and store.activity() == []


def test_a_history_the_api_rejects_is_dropped_instead_of_failing_forever(tmp_path):
    class BadRequestError(Exception):
        pass

    class Rejects(FakeClient):
        def _create(self, **kw):
            self.calls.append(kw)
            if len(kw["messages"]) > 1:
                raise BadRequestError("historial inválido")
            return text("ok")

    c = Rejects()
    c.messages.create = c._create
    a = Agent(c, [], Config())
    a.handle("uno")
    assert "problema" in a.handle("dos")
    assert a.handle("tres") == "ok"


def test_today_shows_unread_notes_and_what_was_done(tmp_path):
    c, store, *_ = client(tmp_path)
    store.add_note("filtro de la torre", NOW)
    store.add_activity("Anoté una nota", datetime.now())
    c.post("/notifications", json={"app": "com.whatsapp", "chat": "Ana", "text": "hola", "key": "1", "ts": datetime.now().isoformat()})
    today = c.get("/today").json()
    assert today["unread"] == ["Ana: hola"] and today["unread_count"] == 1
    assert today["notes"] == ["11/12/2026: filtro de la torre"]
    assert today["done"][0].endswith("Anoté una nota")


def test_an_internal_error_leaves_a_trace(tmp_path, caplog):
    c, store, *_ = client(tmp_path)

    def broken(**kw):
        raise RuntimeError("se rompió")

    store.notes = broken
    safe = type(c)(c.app, raise_server_exceptions=False)
    safe.headers.update(c.headers)
    assert safe.get("/today").status_code == 500
    assert any(r.name == "root" and "/today" in r.getMessage() and r.exc_info for r in caplog.records)


def test_forgetting_everything_also_clears_the_running_conversation(tmp_path):
    fake = FakeClient(text("Mucho gusto."), text("ok"), text("ok"))
    c, *_ = client(tmp_path, fake)
    c.post("/utterance", json={"text": "me llamo Juan"})
    c.delete("/learned")
    c.post("/utterance", json={"text": "hola"})
    assert len(fake.calls[-1]["messages"]) == 1
