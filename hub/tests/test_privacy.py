"""Códigos de verificación fuera, olvidar una app silenciada y respaldo semanal."""
import sqlite3
from datetime import datetime, timedelta

from aurora.backup import backup_if_due
from aurora.config import Config
from aurora.inbox import Inbox, Notification
from aurora.codes import HIDDEN, has_code
from aurora.store import Store

NOW = datetime(2026, 12, 11, 9, 0)


def n(text, chat="Banco", key="k", app="com.nu.production"):
    return Notification(app, chat, text, key, NOW)


def test_verification_codes_are_recognised():
    for t in ["Tu código de verificación es 482913", "G-482913 es tu código de Google", "Your WhatsApp code: 123-456",
              "Clave dinámica 99812345 para tu transferencia", "482913 es tu NIP temporal (OTP)", "Usa el token 4821 para entrar"]:
        assert has_code(t), t


def test_ordinary_messages_are_not_hidden():
    for t in ["Compra por $1,200.50 en OXXO", "Nos vemos a las 18:00", "Mi cel es 5512345678", "el código quedó muy bien",
              "Cargo de $4500 con tu tarjeta", None, ""]:
        assert not has_code(t), t


def test_codes_never_reach_the_inbox_or_the_database(tmp_path):
    path = str(tmp_path / "a.db")
    box = Inbox(Config(), Store(path), now=lambda: NOW)
    box.ingest(n("Tu código es 482913"))
    box.sync([n("Tu código es 482913"), n("hola", chat="Código 5512 de acceso", key="k2")])
    assert [(x.text, x.chat) for x in box.unread()] == [(HIDDEN, "Banco"), ("hola", HIDDEN)]
    dump = "\n".join(sqlite3.connect(path).iterdump())
    assert "482913" not in dump and "5512" not in dump


def test_codes_already_saved_are_scrubbed_on_start(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    store.save_notification(n("Tu código es 482913"))
    assert Inbox(Config(), store, now=lambda: NOW).unread()[0].text == HIDDEN
    assert store.load_notifications()[0].text == HIDDEN


def test_silencing_an_app_forgets_what_it_had(tmp_path):
    box = Inbox(Config(), Store(str(tmp_path / "a.db")), now=lambda: NOW)
    box.ingest(n("a", app="com.instagram.android", key="1"))
    box.ingest(n("b", key="2"))
    assert box.forget_app("com.instagram.android") == 1
    assert [x.text for x in box.unread()] == ["b"]


def test_daily_backup_keeps_only_the_latest(tmp_path):
    store, folder = Store(str(tmp_path / "a.db")), tmp_path / "respaldos"
    store.add_task("chillers")
    first = backup_if_due(store, folder, NOW, keep=2)
    assert first.name == "aurora-2026-12-11.db"
    copy = sqlite3.connect(first)
    assert copy.execute("SELECT text FROM tasks").fetchall() == [("chillers",)]
    copy.close()
    assert backup_if_due(store, folder, NOW + timedelta(hours=10), keep=2) is None   # 0.25: una al día (mismo día, no)
    for week in (1, 2, 3):
        backup_if_due(store, folder, NOW + timedelta(weeks=week), keep=2)
    assert sorted(p.name for p in folder.iterdir()) == ["aurora-2026-12-25.db", "aurora-2027-01-01.db"]


def test_sync_forgets_the_apps_the_phone_silenced(tmp_path):
    from fastapi.testclient import TestClient
    from aurora.agent import Agent
    from aurora.api import create_app
    from aurora.outbox import Outbox
    from aurora.reply_gate import ReplyGate
    from tests.test_agent import FakeClient
    box = Inbox(Config(), now=lambda: NOW)
    c = TestClient(create_app(Agent(FakeClient(), [], Config()), box, ReplyGate(lambda a, b: None), Outbox()))
    c.post("/notifications", json={"app": "com.instagram.android", "chat": "x", "text": "a", "key": "1", "ts": "2026-12-11T09:00:00"})
    assert c.post("/notifications/sync", json={"items": []}).status_code == 200   # una app anterior no manda la lista
    assert [x.app for x in box.seen_today()] == ["com.instagram.android"]
    assert c.post("/notifications/sync", json={"items": [], "muted": ["com.instagram.android"]}).status_code == 200
    assert box.seen_today() == [] and box.unread() == []


def test_a_damaged_base_is_not_backed_up_over_the_good_copies(tmp_path):
    store, folder = Store(str(tmp_path / "a.db")), tmp_path / "respaldos"
    backup_if_due(store, folder, NOW, keep=2)
    store.quick_check = lambda: "*** in database main *** Page 7: btreeInitPage() returns error code 11"
    assert backup_if_due(store, folder, NOW + timedelta(days=1), keep=2) is None
    assert [p.name for p in folder.iterdir()] == ["aurora-2026-12-11.db"]
