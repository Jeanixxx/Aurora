"""Entradas que tumbaban al hub (halladas atacándolo a propósito)."""
from datetime import datetime, timedelta

import pytest

from aurora.bank import detect_charge
from aurora.calendar import FakeCalendar
from aurora.config import Config
from aurora.inbox import Inbox, Notification
from aurora.outbox import Outbox
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.store import Store
from aurora.tools import build_tools, task_tools
from tests.test_phases import client

N = {"app": "com.whatsapp", "chat": "x", "text": "hola", "key": "k", "ts": "2026-12-11T09:00:00"}
JSON = {"content-type": "application/json"}
LONE = r'"\ud800"'   # medio emoji, tal como viaja en JSON


def safe_client(tmp_path):
    c, *_ = client(tmp_path)
    return type(c)(c.app, raise_server_exceptions=False)


def test_a_time_with_zone_does_not_break_every_later_notification(tmp_path):
    c = safe_client(tmp_path)
    for i, ts in enumerate(["2026-12-11T09:00:00", "2026-12-11T09:00:00Z", "0001-01-01T00:00:00Z", "9999-12-31T23:59:59-06:00", N["ts"]]):
        assert c.post("/notifications", json={**N, "key": str(i), "ts": ts}).status_code == 200, ts


def test_a_zoned_time_saved_earlier_does_not_stop_the_hub_from_starting(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    store.save_notification(Notification("a", "x", "t", "1", datetime.fromisoformat("2026-12-11T09:00:00+00:00")))
    store.save_notification(Notification("a", "x", "t", "2", datetime(2026, 12, 11, 8)))
    assert len(Inbox(Config(), store, now=lambda: datetime(2026, 12, 11, 12)).unread()) == 2


@pytest.mark.parametrize("path", ["/notifications", "/utterance", "/results", "/notifications/sync", "/reminders/scheduled"])
@pytest.mark.parametrize("body", [
    '{"id":NaN}',
    '{"text":' + LONE + '}',
    '{"app":"a","key":"k","ts":"2026-12-11T09:00:00","text":' + LONE + '}',
], ids=["nan", "lone", "lone-full"])
def test_malformed_bodies_never_crash(tmp_path, path, body):
    assert safe_client(tmp_path).post(path, content=body.encode(), headers=JSON).status_code < 500


def test_huge_ids_are_rejected(tmp_path):
    c = safe_client(tmp_path)
    assert c.delete("/learned/facts/99999999999999999999").status_code == 422
    assert c.post("/reminders/scheduled", json={"items": [{"id": 10**30, "due": "x"}]}).status_code == 422


@pytest.mark.parametrize("said,amount", [("Compra por $4500 en OXXO", 4500.0), ("Cargo de $12000.50 con tu tarjeta", 12000.5),
                                         ("Compra por $1,200 en X", 1200.0), ("Compra por $80", 80.0)])
def test_bank_amounts_are_read_whole(said, amount):
    assert detect_charge("com.bbva", "BBVA", said)[0] == amount


def test_one_bad_delivery_never_loses_the_other_commands():
    box, done = Outbox(), []
    box.push({"type": "speak"}, on_delivered=lambda: 1 / 0)
    box.push({"type": "speak"}, on_delivered=lambda: done.append(1))
    assert len(box.pop_all()) == 2 and done == [1]


def test_a_repeating_reminder_at_the_end_of_the_calendar_just_ends(tmp_path):
    sent = []
    s = Scheduler(Store(str(tmp_path / "a.db")), lambda r, d: sent.append(d))
    s.schedule("fin", datetime(9999, 12, 31, 9), "daily")
    s.tick(datetime(9999, 12, 31, 10))
    sent[0]()
    assert s.pending() == []


def make_tools(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    sched = Scheduler(store, lambda r, d: None)
    tools = build_tools(sched, Inbox(Config()), FakeCalendar(), ReplyGate(lambda a, b: None)) + task_tools(store)
    return {t.name: t.fn for t in tools}, store, sched


def test_long_lists_are_trimmed_before_going_to_claude(tmp_path):
    tools, store, sched = make_tools(tmp_path)
    for i in range(150):
        store.add_task(f"{i} " + "t" * 200)
        sched.schedule(f"r{i} " + "x" * 200, datetime(2030, 1, 1) + timedelta(hours=i))
    for name in ("list_tasks", "list_reminders"):
        out = tools[name]()
        assert len(out) < 13_000 and "no caben" in out and out.startswith("#1 "), name


def test_a_reminder_needs_some_text(tmp_path):
    tools, _, sched = make_tools(tmp_path)
    assert "qué" in tools["set_reminder"]("  ", "2030-01-01T10:00:00").lower() and sched.pending() == []
