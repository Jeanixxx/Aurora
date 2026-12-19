"""0.24: el hub le dice a la app qué cambió (ui.ops) y qué vista abrir (ui.view). Lo decide el código, no el modelo."""
from datetime import datetime, timedelta

import pytest
from fastapi.testclient import TestClient

from aurora.agent import Agent
from aurora.api import create_app
from aurora.calendar import FakeCalendar
from aurora.config import Config
from aurora.inbox import Inbox
from aurora.ops import Ops
from aurora.outbox import Outbox
from aurora.phone_tools import phone_tools
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.screens import view_for
from aurora.store import Store
from aurora.tools import build_tools, memory_tools, task_tools
from tests.test_agent import FakeClient, text, tool

DAY = (datetime.now() + timedelta(days=2)).date().isoformat()


def world(tmp_path, *steps):
    store, outbox = Store(str(tmp_path / "a.db")), Outbox()
    sched = Scheduler(store, lambda r, done: None)
    gate = ReplyGate(lambda c, t: None)
    tools = (build_tools(sched, Inbox(Config()), FakeCalendar(), gate) + task_tools(store, gate=gate)
             + memory_tools(store, gate) + phone_tools(outbox, gate, wait=0.1))
    agent = Agent(FakeClient(*steps), tools, Config())
    app = create_app(agent, Inbox(Config()), gate, outbox, store=store, sched=sched, now=lambda: datetime(2026, 12, 15, 12))
    return TestClient(app), store


def test_a_new_reminder_says_what_was_added(tmp_path):
    c, store = world(tmp_path, tool("set_reminder", text="llamar al banco", due_iso=f"{DAY}T09:00:00"), text("Listo."))
    out = c.post("/utterance", json={"text": "recuérdame llamar al banco"}).json()
    assert out["show"] == "reminders" and "stay" not in out
    assert out["ui"]["ops"] == [{"op": "added", "kind": "reminder", "id": 1}]


def test_every_change_of_the_turn_travels_even_if_another_window_opens(tmp_path):
    c, store = world(tmp_path, tool("add_task", text="cinta"), tool("add_note", text="idea"), text("Listo."))
    out = c.post("/utterance", json={"text": "x"}).json()
    assert out["show"] == "notes"   # se abre la de la última herramienta
    assert out["ui"]["ops"] == [{"op": "added", "kind": "task", "id": 1}, {"op": "added", "kind": "note", "id": 1}]


def test_ops_are_only_of_this_turn(tmp_path):
    c, store = world(tmp_path, tool("add_task", text="cinta"), text("Listo."), text("Hola."))
    c.post("/utterance", json={"text": "x"})
    assert "ui" not in c.post("/utterance", json={"text": "hola"}).json()


def test_complete_and_move_tasks(tmp_path):
    c, store = world(tmp_path, tool("complete_task", id=1), text("Hecho."), tool("move_task", id=2, estado="en curso"), text("Listo."))
    store.add_task("cinta"), store.add_task("reporte")
    store.ops.clear()
    out = c.post("/utterance", json={"text": "ya compré la cinta"}).json()
    assert out["ui"]["ops"] == [{"op": "done", "kind": "task", "id": 1}]
    out = c.post("/utterance", json={"text": "empiezo el reporte"}).json()
    assert out["show"] == "board" and out["ui"]["view"] == {"tasks": "board"}
    assert out["ui"]["ops"] == [{"op": "moved", "kind": "task", "id": 2, "to": "doing"}]


def test_a_voice_delete_waits_for_yes_and_then_reports_the_op(tmp_path):
    c, store = world(tmp_path, tool("delete_task", ids=[1]), text("¿Borro el pendiente «cinta»?"))
    store.add_task("cinta")
    out = c.post("/utterance", json={"text": "borra la cinta"}).json()
    assert out["confirm"] is True and "ops" not in out.get("ui", {})   # todavía no se borró nada
    out = c.post("/utterance", json={"text": "sí"}).json()
    assert out["ui"]["ops"] == [{"op": "deleted", "kind": "task", "id": 1}] and store.task_item(1) is None


def test_the_voice_respects_the_three_in_progress(tmp_path):
    c, store = world(tmp_path, tool("move_task", id=4, estado="en curso"), text("Ya tienes 3."))
    for i in range(4):
        store.add_task(f"t{i}")
    for i in range(1, 4):
        store.set_task_status(i, "doing", datetime.now())
    c.post("/utterance", json={"text": "empiezo t3"})
    assert store.task_item(4)["status"] == "todo"


@pytest.mark.parametrize("args,show,view", [
    ({"ventana": "calendario", "vista": "semana", "fecha": "2026-12-22"}, "calendar", {"calendar": "week", "date": "2026-12-22"}),
    ({"ventana": "calendario", "fecha": "2026-12-22"}, "calendar", {"calendar": "day", "date": "2026-12-22"}),
    ({"ventana": "tablero"}, "board", {"tasks": "board"}),
    ({"ventana": "pendientes", "filtro": "hoy"}, "tasks", {"tasks": "list", "filter": "today"}),
    ({"ventana": "pendientes", "vista": "tablero"}, "tasks", {"tasks": "board"}),
    ({"ventana": "notas"}, "notes", None),
])
def test_show_me_opens_the_asked_view_and_stays(tmp_path, args, show, view):
    c, _ = world(tmp_path, tool("mostrar_ventana", **args), text("Aquí está."))
    out = c.post("/utterance", json={"text": "muéstrame"}).json()
    assert out["show"] == show and out["stay"] is True
    assert out.get("ui", {}).get("view") == view


def test_closed_values_only():
    calls = [("mostrar_ventana", {"ventana": "calendario", "vista": "trimestre", "fecha": "el 22", "filtro": "urgentes"})]
    assert view_for(calls, "calendar") == {}
    # una vista de otra ventana no se cuela
    assert view_for([("mostrar_ventana", {"ventana": "notas", "vista": "semana"})], "notes") == {}
    ops = Ops()
    for bad in [("blinked", "task", 1), ("added", "evento", 1), ("added", "task", -1), ("added", "task", "1"), ("added", "task", True)]:
        with pytest.raises(ValueError):
            ops.add(*bad)
    ops.add("moved", "task", 2, to="<script>", day="mañana", time="ahorita")
    assert ops.items() == [{"op": "moved", "kind": "task", "id": 2}]


def test_the_tool_rejects_unknown_views(tmp_path):
    outbox, gate = Outbox(), ReplyGate(lambda c, t: None)
    show = {t.name: t for t in phone_tools(outbox, gate)}["mostrar_ventana"].fn
    assert "No hay una vista" in show("calendario", vista="trimestre")
    assert "AAAA-MM-DD" in show("calendario", fecha="el 22")
    assert show("calendario", vista="semana").startswith("Listo")


def test_task_with_time_by_voice_asks_for_early_hours(tmp_path):
    c, store = world(tmp_path, tool("add_task", text="cinta", dia=DAY, hora="3:00"), text("¿De la madrugada?"),
                     tool("add_task", text="cinta", dia=DAY, hora="15:30"), text("Listo."))
    c.post("/utterance", json={"text": "pendiente a las 3"})
    assert store.tasks() == []
    c.post("/utterance", json={"text": "de la tarde"})
    assert store.task_item(1)["time"] == "15:30"


def test_tool_add_note_returns_and_records_the_id(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    assert store.add_note("hola") == 1 and store.add_note("  ") is None
