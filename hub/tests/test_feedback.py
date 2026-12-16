"""Fallos vistos en conversaciones reales con Aurora (diciembre 2026)."""
from datetime import datetime, timedelta

import pytest

from aurora.agent import PROGRAM_NOTE, Agent
from aurora.config import Config
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.store import Store
from aurora.tools import task_tools
from tests.test_agent import FakeClient, text, tool
from tests.test_phases import client

NOW = datetime(2026, 12, 11, 7, 0)


def test_answers_written_by_the_program_are_marked_as_facts():
    c = FakeClient(text("ok"))
    a = Agent(c, [], Config())
    a.remember_turn("sí", "No lo anoté en Ábaco: tardó demasiado.")
    a.handle("hola")
    first = c.calls[0]["messages"][0]["content"]
    assert first.startswith("sí") and PROGRAM_NOTE in first


def test_empty_text_never_enters_the_conversation():
    c = FakeClient(text(""), text("ok"))
    a = Agent(c, [], Config())
    assert a.handle("anota eso")
    a.handle("hola")
    assert all(m["content"] for m in c.calls[1]["messages"])
    assert a.handle("   ") and len(c.calls) == 2


class BadRequestError(Exception):
    pass


def test_a_failure_after_doing_something_says_so_and_is_logged(tmp_path, caplog):
    class Breaks(FakeClient):
        def __init__(self):
            super().__init__(tool("add_task", text="x"))
            create = self.messages.create

            def once(**kw):
                if self.calls:
                    raise BadRequestError("messages.1: detalle que hace falta ver")
                return create(**kw)
            self.messages.create = once

    out = Agent(Breaks(), task_tools(Store(str(tmp_path / "a.db"))), Config()).handle("anota x")
    assert "saldo" not in out and "antes de repetirlo" in out
    assert "detalle que hace falta ver" in caplog.text


@pytest.mark.parametrize("said", ["Sí, regístrate", "sí, anótame", "regístralo por favor"])
def test_ways_of_saying_yes_that_the_dictation_produces(said):
    sent = []
    gate = ReplyGate(lambda *a: None)
    gate.propose("¿Anoto?", lambda: sent.append(1) or "1", verb="note")
    assert gate.answer(said) == "sent" and sent == [1]


def test_discarding_is_only_announced_when_nothing_replaces_it(tmp_path):
    replies = [tool("draft_reply", chat="Mamá", text="voy"), text("¿La envío?"),
               tool("draft_reply", chat="Mamá", text="llego tarde"), text("¿Envío «llego tarde»?"),
               text("Hace sol.")]
    c, *_ = client(tmp_path, FakeClient(*replies))
    c.post("/utterance", json={"text": "dile a mamá que voy"})
    again = c.post("/utterance", json={"text": "mejor dile que llego tarde"}).json()["reply"]
    assert "Descart" not in again and "descart" not in again
    other = c.post("/utterance", json={"text": "cómo está el clima de hoy"}).json()["reply"]
    assert other == "Hace sol. Lo anterior lo descarté."


def test_the_same_reminder_is_not_saved_twice(tmp_path):
    s = Scheduler(Store(str(tmp_path / "a.db")), lambda r, d: None, now=lambda: NOW)
    a = s.schedule("Practicantes", NOW + timedelta(hours=2))
    b = s.schedule("practicantes ", NOW + timedelta(hours=2))
    assert a == b and len(s.pending()) == 1
    s.schedule("Practicantes", NOW + timedelta(days=1))
    assert len(s.pending()) == 2


def test_notes_keep_their_date_and_can_be_searched(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    store.add_note("mantenimiento preventivo de la torre 1", datetime(2026, 12, 10, 9))
    store.add_note("comprar filtro", datetime(2026, 12, 11, 9))
    assert store.notes(find="MANTENIMIENTO") == ["10/12/2026: mantenimiento preventivo de la torre 1"]
    assert len(store.notes()) == 2


def test_the_driving_summary_is_not_repeated_right_away(tmp_path):
    c, *_ = client(tmp_path, FakeClient(text("Resumen."), text("Otro.")))
    assert c.post("/briefing").json()["reply"] == "Resumen."
    assert c.post("/briefing").json()["reply"] == ""   # una vez al día: ni la agenda otra vez ni «Aquí estoy»


@pytest.mark.parametrize("said", ["No, son 2200", "no mejor dile que llego tarde", "no, 500 pesos"])
def test_a_no_that_brings_a_correction_is_listened_to(said):
    gate = ReplyGate(lambda *a: None)
    gate.propose("¿Anoto?", lambda: "1", verb="note")
    assert gate.answer(said) == "other" and gate.pending() is None


@pytest.mark.parametrize("said", ["no", "no, cancélalo", "no, mejor no", "nel, gracias"])
def test_a_plain_no_still_cancels(said):
    gate = ReplyGate(lambda *a: None)
    gate.propose("¿Anoto?", lambda: "1", verb="note")
    assert gate.answer(said) == "cancelled"


def test_cancelling_a_note_does_not_talk_about_sending(tmp_path):
    c, *_ = client(tmp_path, FakeClient(tool("draft_reply", chat="Mamá", text="voy"), text("¿La envío?")))
    c.post("/utterance", json={"text": "dile a mamá que voy"})
    assert c.post("/utterance", json={"text": "no"}).json()["reply"] == "Cancelado, no envié nada."


def test_the_system_prompt_does_not_ask_for_a_question_after_every_action():
    from aurora.prompts import SYSTEM
    assert "no cierres con otra pregunta" in SYSTEM
