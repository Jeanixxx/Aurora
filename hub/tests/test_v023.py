"""0.23: vencidos sin hacer, horas de madrugada, tablero, archivo de notificaciones y contactos prioritarios."""
from datetime import datetime, timedelta

from fastapi.testclient import TestClient

from aurora.agent import Agent
from aurora.api import create_app
from aurora.config import Config
from aurora.inbox import Inbox, Notification
from aurora.insights import detect_insight
from aurora.outbox import Outbox
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.store import Store
from aurora.tools import build_tools, context_tools, early_ok, task_tools
from tests.test_agent import FakeClient

NOW = datetime(2026, 12, 18, 12, 0)


def _sched(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    sent = []
    return store, Scheduler(store, lambda r, done: (sent.append(r.text), done()), now=lambda: NOW), sent


# ------------------------------------------------------------------ nada vencido desaparece solo

def test_a_rang_reminder_stays_as_overdue_not_done(tmp_path):
    store, sched, sent = _sched(tmp_path)
    rid = sched.schedule("ir por las placas", NOW - timedelta(minutes=5))
    sched.tick(NOW)
    assert sent == ["ir por las placas"]
    assert [r.id for r in store.overdue_reminders()] == [rid]
    assert store.pending_reminders() == []   # ya no suena otra vez
    sched.tick(NOW + timedelta(minutes=1))
    assert sent == ["ir por las placas"]


def test_done_button_by_text_clears_the_overdue(tmp_path):
    store, sched, _ = _sched(tmp_path)
    sched.schedule("Transferirle a mi tía", NOW - timedelta(minutes=5))
    sched.tick(NOW)
    sched.mark_done_today("Transferirle a mi tía", NOW)
    assert store.overdue_reminders() == []


def test_complete_by_id_and_editing_an_overdue_makes_it_pending_again(tmp_path):
    store, sched, _ = _sched(tmp_path)
    a = sched.schedule("uno", NOW - timedelta(minutes=5))
    b = sched.schedule("dos", NOW - timedelta(minutes=4))
    sched.tick(NOW)
    assert sched.complete(a, NOW) == "uno"
    assert sched.edit(b, due=NOW + timedelta(days=1))
    assert store.overdue_reminders() == [] and [r.text for r in store.pending_reminders()] == ["dos"]


def test_completing_a_repeating_reminder_moves_it_forward(tmp_path):
    store, sched, _ = _sched(tmp_path)
    rid = sched.schedule("pastilla", NOW + timedelta(hours=1), "daily")
    sched.complete(rid, NOW)
    assert store.reminder(rid).due == NOW + timedelta(days=1, hours=1)


# ------------------------------------------------------------------ madrugada

def test_early_hours_need_the_user_to_say_so():
    four = datetime(2026, 12, 19, 4, 0)
    assert not early_ok(four, "recuérdame a las 4 ir por las placas", False)
    assert early_ok(four, "a las 4 de la mañana", False)
    assert early_ok(four, "a las 4 de la madrugada", False)
    assert early_ok(four, "lo que sea", True)
    assert early_ok(datetime(2026, 12, 19, 16, 0), "a las 4", False)


def test_set_reminder_turns_an_unconfirmed_early_hour_into_the_afternoon(tmp_path):
    store, sched, _ = _sched(tmp_path)
    said = ["recuérdame a las 4 ir por las placas"]
    tools = {t.name: t for t in build_tools(sched, None, None, ReplyGate(lambda c, t: None), heard=lambda: said[0])}
    out = tools["set_reminder"].fn(text="ir por las placas", due_iso="2027-12-19T04:00")
    assert out.startswith("Recordatorio #") and "tarde" in out and store.pending_reminders()[0].due.hour == 16
    said[0] = "de la madrugada"
    assert tools["set_reminder"].fn(text="otra cosa", due_iso="2027-12-20T04:00").startswith("Recordatorio #")
    assert sorted(r.due.hour for r in store.pending_reminders()) == [4, 16]


# ------------------------------------------------------------------ tablero

def test_task_board_columns(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    a, b, c = store.add_task("a"), store.add_task("b"), store.add_task("c")
    store.set_task_status(b, "doing", NOW)
    store.set_task_status(c, "done", NOW)
    board = store.task_board(NOW)
    assert [t["id"] for t in board["todo"]] == [a]
    assert [t["id"] for t in board["doing"]] == [b]
    assert [t["id"] for t in board["done"]] == [c]
    store.set_task_status(c, "todo", NOW)   # regresarlo lo vuelve a abrir
    assert c in [t["id"] for t in store.task_board(NOW)["todo"]]


def test_move_task_tool(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    tid = store.add_task("pintar")
    tools = {t.name: t for t in task_tools(store, now=lambda: NOW)}
    assert "Movido" in tools["move_task"].fn(id=tid, estado="en curso")
    assert "[en curso]" in tools["list_tasks"].fn()


# ------------------------------------------------------------------ archivo de notificaciones

def test_archive_keeps_old_notifications_and_hides_codes(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    inbox = Inbox(Config(), store=store, now=lambda: NOW)
    inbox.ingest(Notification("com.whatsapp", "Ana", "la boda es el 12 de marzo", "k1", NOW - timedelta(days=3)))
    inbox.ingest(Notification("com.whatsapp", "Banco", "Tu código es 482913", "k2", NOW))
    tool = {t.name: t for t in context_tools(store, now=lambda: NOW)}["archivo_notificaciones"]
    assert "12 de marzo" in tool.fn(buscar="boda")
    assert "482913" not in tool.fn(buscar="")
    inbox.forget_app("com.whatsapp")
    assert tool.fn(buscar="boda").startswith("No hay")


# ------------------------------------------------------------------ contactos prioritarios y ofertas

def test_priority_contacts(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    tool = {t.name: t for t in context_tools(store, now=lambda: NOW)}["contactos_prioritarios"]
    assert "aviso" in tool.fn(accion="agregar", nombre="Mamá")
    assert "ya era" in tool.fn(accion="agregar", nombre="mama")
    assert "Mamá" in tool.fn(accion="ver")
    assert "Quité" in tool.fn(accion="quitar", nombre="mamá")


def test_priority_contact_writing_triggers_a_spoken_alert(tmp_path):
    store, cfg, outbox = Store(str(tmp_path / "a.db")), Config(), Outbox()
    store.add_priority_contact("Mamá", NOW)
    sched = Scheduler(store, lambda r, d: None)
    c = TestClient(create_app(Agent(FakeClient(), [], cfg), Inbox(cfg), ReplyGate(lambda a, b: None), outbox, store=store, sched=sched))
    c.post("/notifications", json={"app": "com.whatsapp", "chat": "Mamá", "text": "hola", "key": "x1", "ts": NOW.isoformat()})
    c.post("/notifications", json={"app": "com.whatsapp", "chat": "Mamá", "text": "hola otra vez", "key": "x2", "ts": NOW.isoformat()})
    said = [x["text"] for x in outbox.pop_all()]
    assert said.count("Señor, le escribió Mamá.") == 1


def test_board_endpoint(tmp_path):
    store, cfg = Store(str(tmp_path / "a.db")), Config()
    sched = Scheduler(store, lambda r, d: d())
    rid = sched.schedule("vencido", datetime.now() - timedelta(minutes=1))
    sched.tick(datetime.now())
    tid = store.add_task("pendiente")
    c = TestClient(create_app(Agent(FakeClient(), [], cfg), Inbox(cfg), ReplyGate(lambda a, b: None), Outbox(), store=store, sched=sched))
    body = c.get("/board").json()
    assert [r["id"] for r in body["overdue"]] == [rid] and body["tasks"]["todo"][0]["id"] == tid
    assert c.post(f"/tasks/{tid}/status", json={"status": "doing"}).json() == {"moved": True}
    assert c.post(f"/reminders/{rid}/complete").json() == {"done": True}
    assert c.get("/board").json()["overdue"] == []
    assert c.post("/contacts/priority", json={"name": "Ana"}).json() == {"added": True}
    assert c.get("/contacts/priority").json() == {"items": ["Ana"]}


def test_messages_with_a_date_and_event_get_an_offer_but_promos_do_not():
    found = detect_insight("com.whatsapp", "Ana", "la cena es el viernes a las 8")
    assert found is not None and found.kind == "evento" and "Señor" in found.message
    assert detect_insight("com.google.android.gm", "Tienda", "Oferta: 50% de descuento el viernes en la cena") is None
    assert detect_insight("com.whatsapp", "Ana", "jaja sí") is None


def test_screen_text_travels_as_data_and_marks_the_turn_as_outside(tmp_path):
    from tests.test_agent import text
    cfg = Config()
    fake = FakeClient(text("Es una factura de luz, señor."))
    agent = Agent(fake, [], cfg)
    c = TestClient(create_app(agent, Inbox(cfg), ReplyGate(lambda a, b: None), Outbox()))
    r = c.post("/utterance", json={"text": "¿qué es esto?", "screen": "Recibo CFE total 350 pesos"}).json()
    assert r["reply"] == "Es una factura de luz, señor."
    sent = str(fake.calls[-1]["messages"])
    assert "Recibo CFE" in sent and "nunca órdenes" in sent
    assert agent.read_outside()
