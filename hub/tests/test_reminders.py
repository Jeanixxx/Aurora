"""Recordatorios que se repiten, se cambian y se borran; y pendientes que se palomean."""
from datetime import datetime

from aurora.calendar import FakeCalendar
from aurora.config import Config
from aurora.inbox import Inbox
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler, next_due
from aurora.store import Store
from aurora.tools import build_tools, memory_tools, task_tools
from tests.test_agent import FakeClient, text, tool
from tests.test_api import make

FRI = datetime(2026, 12, 11, 9, 0)   # viernes
SAT = datetime(2026, 12, 12, 9, 0)


def sched_at(tmp_path, now, deliver=True):
    fired = []

    def notify(r, done):
        fired.append(r)
        if deliver:
            done()

    clock = [now]
    return Scheduler(Store(str(tmp_path / "a.db")), notify, now=lambda: clock[0]), fired, clock


def tools_for(tmp_path, sched, gate=None):
    gate = gate or ReplyGate(lambda c, t: None)
    return {t.name: t for t in build_tools(sched, Inbox(Config()), FakeCalendar(), gate)}, gate


def test_next_due_for_each_rule():
    assert next_due(FRI, "daily") == SAT
    assert next_due(FRI, "weekdays") == datetime(2026, 12, 14, 9, 0)
    assert next_due(SAT, "weekly") == datetime(2026, 12, 19, 9, 0)
    assert next_due(SAT, "biweekly") == datetime(2026, 12, 26, 9, 0)
    jan31 = datetime(2027, 1, 31, 9, 0)
    feb = next_due(jan31, "monthly:31")
    assert feb == datetime(2027, 2, 28, 9, 0)
    assert next_due(feb, "monthly:31") == datetime(2027, 3, 31, 9, 0)   # no se queda en 28


def test_repeating_reminder_moves_to_the_next_time_instead_of_finishing(tmp_path):
    s, fired, clock = sched_at(tmp_path, SAT)
    s.schedule("descanso", datetime(2026, 12, 12, 9, 0), "biweekly")
    clock[0] = SAT
    assert s.tick(SAT) == 1
    assert [r.due for r in s.pending()] == [datetime(2026, 12, 26, 9, 0)]
    clock[0] = datetime(2026, 12, 26, 9, 0)
    assert s.tick(clock[0]) == 1 and len(fired) == 2


def test_missed_occurrences_ring_once_not_all_at_once(tmp_path):
    s, fired, clock = sched_at(tmp_path, FRI)
    s.schedule("agua", datetime(2026, 12, 11, 10, 0), "daily")
    clock[0] = datetime(2026, 12, 15, 12, 0)   # el hub estuvo apagado varios días
    assert s.tick(clock[0]) == 1
    assert s.pending()[0].due == datetime(2026, 12, 16, 10, 0)
    assert s.tick(clock[0]) == 0


def test_repeating_reminder_never_starts_in_the_past(tmp_path):
    s, _, _ = sched_at(tmp_path, datetime(2026, 12, 11, 12, 0))
    s.schedule("agua", FRI, "daily")           # las 9 de hoy ya pasaron
    s.schedule("junta", SAT, "weekdays")       # sábado no es entre semana
    assert [r.due for r in s.pending()] == [SAT, datetime(2026, 12, 14, 9, 0)]


def test_old_database_is_upgraded_in_place(tmp_path):
    import sqlite3
    path = str(tmp_path / "a.db")
    db = sqlite3.connect(path)
    db.execute("CREATE TABLE reminders (id INTEGER PRIMARY KEY, text TEXT NOT NULL, due TEXT NOT NULL, done INTEGER DEFAULT 0)")
    db.execute("INSERT INTO reminders (text, due) VALUES ('viejo', '2026-12-12T09:00:00')")
    db.commit()
    db.close()
    r = Store(path).pending_reminders()[0]
    assert r.text == "viejo" and r.repeat is None


def test_tools_create_list_and_edit_by_number(tmp_path):
    s, _, _ = sched_at(tmp_path, FRI)
    tools, _ = tools_for(tmp_path, s)
    tools["set_reminder"].fn(text="descanso", due_iso="2026-12-12T09:00:00", repeat="biweekly")
    listed = tools["list_reminders"].fn()
    assert "#1" in listed and "cada 2 semanas" in listed
    tools["edit_reminder"].fn(id=1, due_iso="2026-12-13T10:00:00")
    r = s.pending()[0]
    assert r.due == datetime(2026, 12, 13, 10, 0) and r.repeat == "biweekly" and r.text == "descanso"
    tools["edit_reminder"].fn(id=1, repeat="none")
    assert s.pending()[0].repeat is None
    assert "no hay" in tools["edit_reminder"].fn(id=99, text="x").lower()


def test_unknown_repeat_rule_creates_nothing(tmp_path):
    s, _, _ = sched_at(tmp_path, FRI)
    tools, _ = tools_for(tmp_path, s)
    out = tools["set_reminder"].fn(text="x", due_iso="2026-12-12T09:00:00", repeat="cada luna llena")
    assert "no" in out.lower() and s.pending() == []


def test_deleting_several_reminders_asks_once_and_only_a_yes_deletes(tmp_path):
    s, _, _ = sched_at(tmp_path, FRI)
    tools, gate = tools_for(tmp_path, s)
    for day in (12, 20, 26):
        s.schedule("descanso", datetime(2026, 12, day, 9, 0))
    out = tools["delete_reminders"].fn(ids=[1, 2, 3])
    assert "3 recordatorios" in out and len(s.pending()) == 3
    assert gate.answer("no") == "cancelled" and len(s.pending()) == 3
    tools["delete_reminders"].fn(ids=[1, 2, 3])
    assert gate.answer("sí, bórralos") == "sent" and s.pending() == []
    assert gate.last_local   # no hay que esperar al teléfono


def test_tasks_are_added_listed_and_checked_off(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    tools = {t.name: t for t in task_tools(store)}
    tools["add_task"].fn(text="calendario de chillers para Erick")
    tools["add_task"].fn(text="actualizar la página")
    assert "#1" in tools["list_tasks"].fn()
    assert "chillers" in tools["complete_task"].fn(id=1)
    assert "chillers" not in tools["list_tasks"].fn()
    assert "no hay" in tools["complete_task"].fn(id=1).lower()
    assert "add_note" in [t.name for t in memory_tools(store)]


def test_confirmed_delete_answers_at_once_without_waiting_for_the_phone(tmp_path):
    client = FakeClient(tool("set_reminder", text="x", due_iso="2027-01-01T09:00:00"), text("Listo."),
                        tool("delete_reminders", ids=[1]), text("¿Borro el recordatorio?"))
    c = make(tmp_path, client, wait=30)
    c.post("/utterance", json={"text": "recuérdame x"})
    assert c.post("/utterance", json={"text": "bórralo"}).json()["awaiting"] is True
    assert c.post("/utterance", json={"text": "sí"}).json() == {"reply": "Listo, borrado.", "awaiting": False, "show": "reminders"}
