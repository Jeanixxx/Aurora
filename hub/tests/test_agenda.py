"""0.24: la agenda nueva (calendario, recordatorios, pendientes y notas) desde la pantalla, y los pendientes con hora que suenan."""
import sqlite3
from datetime import datetime, timedelta

import pytest

from aurora.scheduler import Scheduler
from aurora.store import TASK_ALARM, Limit, Store
from tests.test_phases import client

TOMORROW = (datetime.now() + timedelta(days=1)).date().isoformat()


def test_an_old_database_opens_and_gains_the_new_columns(tmp_path):
    path = tmp_path / "vieja.db"
    db = sqlite3.connect(path)   # la forma de 0.23
    db.execute("CREATE TABLE reminders (id INTEGER PRIMARY KEY, text TEXT NOT NULL, due TEXT NOT NULL, done INTEGER DEFAULT 0, repeat TEXT)")
    db.execute("CREATE TABLE tasks (id INTEGER PRIMARY KEY, text TEXT NOT NULL, done_at TEXT, day TEXT, status TEXT)")
    db.execute("CREATE TABLE notes (id INTEGER PRIMARY KEY, text TEXT NOT NULL, created_at TEXT)")
    db.execute("INSERT INTO reminders (text, due) VALUES ('agua', '2030-01-01T09:00:00')")
    db.execute("INSERT INTO tasks (text, day, status) VALUES ('pintar', '2030-01-01', 'doing')")
    db.execute("INSERT INTO notes (text, created_at) VALUES ('idea', '2026-12-01T10:00:00')")
    db.commit()
    db.close()
    store = Store(str(path))
    assert store.pending_reminders()[0].text == "agua" and store.pending_reminders()[0].dur is None
    item = store.task_item(1)
    assert item["status"] == "doing" and item["time"] is None and item["top"] is False
    assert store.note_items() == [{"id": 1, "text": "idea", "created_at": "2026-12-01T10:00:00", "pin": False, "updated_at": None}]
    Store(str(path))   # abrirla dos veces no vuelve a migrar ni falla


def test_no_more_than_three_in_progress(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    ids = [store.add_task(f"t{i}") for i in range(4)]
    for i in ids[:3]:
        store.set_task_status(i, "doing", datetime.now())
    with pytest.raises(Limit):
        store.set_task_status(ids[3], "doing", datetime.now())
    store.set_task_status(ids[0], "doing", datetime.now())   # volver a ponerlo donde ya está no cuenta como otro
    store.complete_task(ids[0], datetime.now())
    store.set_task_status(ids[3], "doing", datetime.now())   # al terminar uno ya cabe


def test_no_more_than_three_top_tasks(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    ids = [store.add_task(f"t{i}") for i in range(4)]
    now = datetime.now()
    for i in ids[:3]:
        store.set_task_top(i, True, now)
    with pytest.raises(Limit, match="Quita una"):
        store.set_task_top(ids[3], True, now)
    store.set_task_top(ids[0], False, now)
    store.set_task_top(ids[3], True, now)
    assert store.top_count(now) == 3


def test_screen_routes_for_reminders(tmp_path):
    c, store, sched, _ = client(tmp_path)
    r = c.post("/reminders", json={"text": "banco", "day": TOMORROW, "time": "09:00", "dur": 45, "note": "llevar INE"})
    rid = r.json()["id"]
    board = c.get("/board").json()
    got = next(i for i in board["reminders"] if i["id"] == rid)
    assert got["dur"] == 45 and got["note"] == "llevar INE" and got["updated_at"]
    # madrugada: se pide confirmar, salvo que ya tuviera esa hora
    bad = c.post(f"/reminders/{rid}/reschedule", json={"day": TOMORROW, "time": "03:00"})
    assert bad.status_code == 409 and bad.json()["detail"]["why"] == "madrugada"
    assert c.post(f"/reminders/{rid}/reschedule", json={"day": TOMORROW, "time": "03:00", "confirm_early": True}).status_code == 200
    assert c.post(f"/reminders/{rid}/reschedule", json={"day": TOMORROW, "time": "03:00"}).status_code == 200   # misma hora: ya se confirmó
    # un recordatorio no puede quedar sin hora
    assert c.post(f"/reminders/{rid}/reschedule", json={"day": TOMORROW}).status_code == 422
    assert c.post("/reminders/9999/reschedule", json={"day": TOMORROW, "time": "10:00"}).status_code == 404
    assert c.post(f"/reminders/{rid}/complete").json() == {"done": True}
    assert any(i["id"] == rid for i in c.get("/board").json()["done_reminders"])
    assert c.post(f"/reminders/{rid}/reopen").json() == {"reopened": True}
    assert c.delete(f"/reminders/{rid}").json() == {"deleted": 1}
    assert sched.get(rid) is None


def test_moving_a_reminder_to_the_past_leaves_it_overdue_not_ringing(tmp_path):
    c, store, sched, _ = client(tmp_path)
    rid = c.post("/reminders", json={"text": "x", "day": TOMORROW, "time": "10:00"}).json()["id"]
    yesterday = (datetime.now() - timedelta(days=1)).date().isoformat()
    c.post(f"/reminders/{rid}/reschedule", json={"day": yesterday, "time": "10:00"})
    assert [r.id for r in sched.overdue()] == [rid] and sched.tick(datetime.now()) == 0


def test_all_overdue_to_tomorrow_keeps_the_hour_and_can_be_undone(tmp_path):
    c, store, sched, _ = client(tmp_path)
    past = (datetime.now() - timedelta(days=2)).replace(hour=20, minute=0, second=0, microsecond=0)
    rid = store.add_reminder("proveedor", past)
    store.mark_overdue(rid)
    out = c.post("/reminders/overdue/tomorrow").json()
    assert out["ids"] == [rid] and out["before"] == [{"id": rid, "due": past.isoformat()}]
    assert sched.get(rid).due.isoformat() == f"{TOMORROW}T20:00:00" and not sched.overdue()
    # deshacer: la app lo regresa a su hora de antes y vuelve a quedar vencido
    c.post(f"/reminders/{rid}/reschedule", json={"day": past.date().isoformat(), "time": "20:00"})
    assert [r.id for r in sched.overdue()] == [rid]


def test_screen_routes_for_tasks(tmp_path):
    c, store, *_ = client(tmp_path)
    tid = c.post("/tasks", json={"text": "probar tarjeta", "day": TOMORROW, "time": "15:30", "dur": 90, "top": True}).json()["id"]
    item = store.task_item(tid)
    assert (item["day"], item["time"], item["dur"], item["top"]) == (TOMORROW, "15:30", 90, True)
    assert c.post(f"/tasks/{tid}/schedule", json={"day": None}).json() == {"ok": True}
    assert store.task_item(tid)["day"] is None and store.task_item(tid)["time"] is None   # sin fecha no hay hora
    assert c.post(f"/tasks/{tid}/schedule", json={"day": TOMORROW, "time": "04:00"}).status_code == 409
    assert c.post("/tasks", json={"text": "x", "day": TOMORROW, "time": "02:00"}).status_code == 409
    others = [c.post("/tasks", json={"text": f"t{i}"}).json()["id"] for i in range(3)]
    assert c.post(f"/tasks/{others[0]}/top", json={"on": True}).status_code == 200
    assert c.post(f"/tasks/{others[1]}/top", json={"on": True}).status_code == 200
    full = c.post(f"/tasks/{others[2]}/top", json={"on": True})
    assert full.status_code == 409 and "Quita una" in full.json()["detail"]["message"]
    for i in others:
        c.post(f"/tasks/{i}/status", json={"status": "doing"})
    assert c.post(f"/tasks/{tid}/status", json={"status": "doing"}).status_code == 409
    assert c.delete(f"/tasks/{tid}").json() == {"deleted": 1}
    board = c.get("/board").json()["tasks"]
    assert [t["id"] for t in board["doing"]] == others and board["doing"][0]["status"] == "doing"


def test_screen_routes_for_notes(tmp_path):
    c, store, *_ = client(tmp_path)
    nid = c.post("/notes", json={"text": "regalo para mamá"}).json()["id"]
    assert c.post(f"/notes/{nid}/pin", json={"on": True}).json() == {"ok": True}
    assert c.get("/notes").json()["notes"][0]["pin"] is True
    tid = c.post(f"/notes/{nid}/to-task").json()["task"]
    assert store.task_item(tid)["text"] == "regalo para mamá" and store.note(nid) is None
    assert c.post(f"/notes/{nid}/to-task").status_code == 404
    other = c.post("/notes", json={"text": "otra"}).json()["id"]
    assert c.delete(f"/notes/{other}").json() == {"deleted": 1}


def test_screen_routes_check_ids(tmp_path):
    c, *_ = client(tmp_path)
    assert c.post("/tasks/-1/top", json={"on": True}).status_code == 422
    assert c.delete(f"/notes/{2**63}").status_code == 422
    assert c.post("/tasks", json={"text": "x", "day": "mañana"}).status_code == 422
    assert c.post("/reminders", json={"text": "x", "day": TOMORROW, "time": "25:00"}).status_code == 422


def test_a_task_with_a_time_rings_once_on_the_phone_or_the_hub(tmp_path):
    store, rung = Store(str(tmp_path / "a.db")), []
    now = datetime.now().replace(second=0, microsecond=0)
    sched = Scheduler(store, lambda r, done: rung.append((r.id, r.text)), now=lambda: now)
    soon = now + timedelta(minutes=30)
    tid = store.add_task("cinta", soon.date().isoformat(), f"{soon:%H:%M}")
    up = [i for i in sched.upcoming(now, tasks=True) if i.get("kind") == "task"]
    assert up == [{"id": TASK_ALARM + tid, "due": soon.isoformat(), "text": "cinta", "kind": "task", "task": tid}]
    assert not [i for i in sched.upcoming(now) if i.get("kind") == "task"]   # el calendario no las mezcla con recordatorios
    sched.tick(soon)
    assert rung == [(TASK_ALARM + tid, "cinta")]
    sched.tick(soon + timedelta(minutes=1))
    assert len(rung) == 1   # una sola vez
    # con la alarma ya puesta en el teléfono, el hub no la repite
    later = soon + timedelta(hours=1)
    store.schedule_task(tid, later.date().isoformat(), f"{later:%H:%M}")
    sched.phone_scheduled([(TASK_ALARM + tid, later.isoformat())])
    sched.tick(later)
    assert len(rung) == 1
    # el botón «Hecho» de su notificación lo palomea
    sched.mark_done_today("cinta", later)
    assert store.task_item(tid)["status"] == "done"


def test_a_task_hour_that_passed_long_ago_does_not_ring(tmp_path):
    store, rung = Store(str(tmp_path / "a.db")), []
    now = datetime.now().replace(second=0, microsecond=0)
    sched = Scheduler(store, lambda r, done: rung.append(r.id), now=lambda: now)
    old = now - timedelta(hours=5)
    store.add_task("viejo", old.date().isoformat(), f"{old:%H:%M}")
    sched.tick(now)
    assert rung == []


def test_store_changes_are_recorded_as_ops(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    rid = store.add_reminder("x", datetime(2030, 1, 1, 9))
    tid = store.add_task("y")
    nid = store.add_note("z")
    store.set_task_status(tid, "doing", datetime.now())
    store.complete_task(tid, datetime.now())
    store.update_reminder(rid, "x", datetime(2030, 1, 2, 10), None)
    store.delete_notes([nid, 999])
    assert store.ops.items() == [
        {"op": "added", "kind": "reminder", "id": rid}, {"op": "added", "kind": "task", "id": tid},
        {"op": "added", "kind": "note", "id": nid}, {"op": "moved", "kind": "task", "id": tid, "to": "doing"},
        {"op": "done", "kind": "task", "id": tid}, {"op": "changed", "kind": "reminder", "id": rid, "day": "2030-01-02", "time": "10:00"},
        {"op": "deleted", "kind": "note", "id": nid}]
    store.ops.clear()
    store.update_reminder(rid, "x", datetime(2030, 1, 3, 10), None, record=False)   # lo mueve el programa: no cuenta
    assert store.ops.items() == []
