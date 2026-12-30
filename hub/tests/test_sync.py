"""0.24: los cambios hechos en el teléfono sin conexión llegan al reconectar; los choques se preguntan."""
from datetime import datetime, timedelta

from tests.test_phases import client

TOMORROW = (datetime.now() + timedelta(days=1)).date().isoformat()


def op(seq, kind, what, id=0, base=None, at=None, **data):
    return {"seq": seq, "kind": kind, "op": what, "id": id, "base": base, "at": at or datetime.now().isoformat(timespec="seconds"),
            "data": data}


def test_offline_creations_get_real_ids_and_later_changes_follow_them(tmp_path):
    c, store, sched, _ = client(tmp_path)
    out = c.post("/sync", json={"device": "tel", "ops": [
        op(1, "task", "add", id=-1, text="cinta", day=TOMORROW),
        op(2, "task", "status", id=-1, status="doing"),
        op(3, "reminder", "add", id=-2, text="banco", day=TOMORROW, time="09:00"),
        op(4, "note", "add", id=-3, text="idea"),
        op(5, "note", "pin", id=-3, on=True),
    ]}).json()
    assert out["ids"] == {"-1": 1, "-2": 1, "-3": 1} and all(r["ok"] for r in out["results"]) and "question" not in out
    assert store.task_item(1)["status"] == "doing" and sched.get(1).text == "banco" and store.note(1)["pin"] is True


def test_resending_the_same_batch_does_nothing_twice(tmp_path):
    c, store, *_ = client(tmp_path)
    batch = {"device": "tel", "ops": [op(7, "task", "add", id=-1, text="cinta")]}
    first = c.post("/sync", json=batch).json()
    again = c.post("/sync", json=batch).json()
    assert len(store.tasks()) == 1 and again["ids"] == first["ids"] == {"-1": 1}


def test_conflict_newest_wins_and_aurora_asks(tmp_path):
    c, store, sched, _ = client(tmp_path)
    rid = c.post("/reminders", json={"text": "proveedor", "day": TOMORROW, "time": "09:00"}).json()["id"]
    seen = sched.get(rid).updated_at
    # el teléfono lo cambió sin red a las 10; después, en la PC, alguien lo puso a las 18 (más reciente)
    old = (datetime.now() - timedelta(minutes=5)).isoformat(timespec="seconds")
    store.update_reminder(rid, "proveedor", datetime.fromisoformat(f"{TOMORROW}T18:00"), None)
    # forzar que la PC sea más nueva que lo que vio el teléfono
    store._db.execute("UPDATE reminders SET updated_at = ? WHERE id = ?", (datetime.now().isoformat(timespec="seconds"), rid))
    store._db.commit()
    out = c.post("/sync", json={"device": "tel", "ops": [
        op(1, "reminder", "reschedule", id=rid, base="2000-01-01T00:00:00", at=old, day=TOMORROW, time="10:00")]}).json()
    assert sched.get(rid).due.strftime("%H:%M") == "18:00"   # ganó la PC, que es más reciente
    assert "proveedor" in out["question"] and "dejé lo de la PC" in out["question"] and out["question"].endswith("¿Lo dejo así o lo cambio?")
    assert seen   # el teléfono sí traía una versión


def test_phone_change_newer_than_the_pc_wins(tmp_path):
    c, store, *_ = client(tmp_path)
    tid = c.post("/tasks", json={"text": "reporte"}).json()["id"]
    store._db.execute("UPDATE tasks SET updated_at = '2026-12-19T10:00:00' WHERE id = ?", (tid,))
    store._db.commit()
    out = c.post("/sync", json={"device": "tel", "ops": [
        op(1, "task", "schedule", id=tid, base="2026-12-19T09:00:00", at="2026-12-19T11:00:00", day=TOMORROW)]}).json()
    assert store.task_item(tid)["day"] == TOMORROW and "dejé lo del teléfono" in out["question"]


def test_deleted_on_the_pc_is_not_revived(tmp_path):
    c, store, *_ = client(tmp_path)
    out = c.post("/sync", json={"device": "tel", "ops": [op(1, "task", "status", id=42, base="x", status="doing")]}).json()
    assert store.task_item(42) is None and "ya estaba borrado" in out["question"]
    quiet = c.post("/sync", json={"device": "tel", "ops": [op(2, "task", "delete", id=43)]}).json()
    assert "question" not in quiet   # borrar algo ya borrado no es un choque


def test_limits_hold_offline_too(tmp_path):
    c, store, *_ = client(tmp_path)
    for i in range(3):
        store.set_task_status(store.add_task(f"t{i}"), "doing", datetime.now())
    tid = store.add_task("cuarto")
    out = c.post("/sync", json={"device": "tel", "ops": [op(1, "task", "status", id=tid, status="doing")]}).json()
    assert store.task_item(tid)["status"] == "todo" and "Ya tienes 3 en curso" in out["question"]


def test_a_bad_change_does_not_stop_the_rest(tmp_path):
    c, store, *_ = client(tmp_path)
    out = c.post("/sync", json={"device": "tel", "ops": [
        op(1, "reminder", "add", id=-1, text="x", day="2026-13-45", time="09:00"),
        op(2, "note", "add", id=-2, text="sigue"),
    ]}).json()
    assert out["results"][0]["ok"] is False and out["results"][1]["ok"] is True and store.note(1)["text"] == "sigue"
    assert c.post("/sync", json={"device": "tel", "ops": [{**op(3, "task", "add"), "op": "explota"}]}).status_code == 422


def test_the_conflict_question_is_remembered_for_the_answer(tmp_path):
    from tests.test_agent import FakeClient, text
    fake = FakeClient(text("Listo, lo cambio."))
    c, store, *_ = client(tmp_path, fake)
    c.post("/sync", json={"device": "tel", "ops": [op(1, "task", "status", id=9, base="x", status="doing")]})
    c.post("/utterance", json={"text": "déjalo así"})
    sent = str(fake.calls[-1]["messages"])
    assert "Nota del programa" in sent and "task #9" in sent and "¿Lo dejo así o lo cambio?" in sent


def test_what_the_phone_sends_is_checked(tmp_path):
    c, store, sched, _ = client(tmp_path)
    out = c.post("/sync", json={"device": "tel", "ops": [
        op(1, "reminder", "add", id=-1, text="x", day=TOMORROW, time="09:00", repeat="cada rato", dur="mucho"),
        op(2, "task", "add", id=-2, text="y", day=TOMORROW, time="99:99"),
        op(3, "task", "add", id=-3, text="z", day="ayer"),
    ]}).json()
    assert out["results"][0]["ok"] is True and sched.get(1).repeat is None and sched.get(1).dur is None
    assert [r["ok"] for r in out["results"][1:]] == [False, False] and store.tasks() == []


def test_mover_un_recordatorio_sin_conexion_conserva_lo_que_dura(tmp_path):
    c, store, sched, _ = client(tmp_path)
    rid = c.post("/reminders", json={"text": "proveedor", "day": TOMORROW, "time": "09:00"}).json()["id"]
    c.post("/sync", json={"device": "tel", "ops": [op(1, "reminder", "reschedule", id=rid, day=TOMORROW, time="11:00", dur=90)]})
    assert sched.get(rid).due.strftime("%H:%M") == "11:00" and sched.get(rid).dur == 90
