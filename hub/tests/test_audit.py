"""Regresiones de la auditoría 0.16.1."""
import os
import sys
import threading
from datetime import datetime, timedelta

from aurora.agent import Agent
from aurora.config import Config
from aurora.env import load_env
from aurora.google import GoogleConnector
from aurora.inbox import Inbox, Notification
from aurora.notion import NotionConnector
from aurora.outbox import Outbox
from aurora.scheduler import Scheduler
from aurora.store import Store
from aurora.tools import Tool, build_tools, memory_tools
from tests.test_agent import FakeClient, text, tool
from tests.test_api import make

TS = datetime(2026, 12, 8, 8, 0)


def _tools(tmp_path, inbox):
    sched = Scheduler(Store(str(tmp_path / "t.db")), lambda r, done: None)
    return {t.name: t for t in build_tools(sched, inbox, None, None)}


def test_env_file_saved_by_notepad_with_bom_is_read(tmp_path, monkeypatch):
    f = tmp_path / ".env"
    f.write_bytes("AURORA_TOKEN=abcdefgh1\n".encode("utf-8-sig"))
    monkeypatch.delenv("AURORA_TOKEN", raising=False)
    assert load_env(str(f)) == 1
    assert os.environ["AURORA_TOKEN"] == "abcdefgh1"


def test_api_docs_are_not_served_without_password(tmp_path):
    c = make(tmp_path, FakeClient())
    for path in ("/docs", "/redoc", "/openapi.json"):
        assert c.get(path).status_code == 404, path


def test_oversized_notification_fields_are_trimmed_not_rejected(tmp_path):
    c = make(tmp_path, FakeClient())
    item = {"app": "wa", "chat": "g" * 400, "text": "t" * 5000, "key": "1", "ts": "2026-12-08T08:00:00"}
    assert c.post("/notifications/sync", json={"items": [item]}).json() == {"active": 1}
    assert c.post("/notifications", json={**item, "key": "2"}).status_code == 200


def test_inbox_survives_concurrent_writes_and_reads():
    inbox, errors = Inbox(Config(), now=lambda: TS), []

    def hammer(fn):
        try:
            for i in range(400):
                fn(i)
        except Exception as e:  # lo que se prueba es que ninguno falle
            errors.append(e)

    jobs = [lambda i: inbox.ingest(Notification("wa", "c", "x", f"a{i}", TS)),
            lambda i: inbox.sync([Notification("wa", "c", "x", f"b{i}", TS)]),
            lambda i: inbox.unread(),
            lambda i: inbox.mark_seen(f"a{i}")]
    threads = [threading.Thread(target=hammer, args=(j,)) for j in jobs * 2]
    before = sys.getswitchinterval()
    sys.setswitchinterval(1e-6)   # cambiar de hilo a cada rato hace que la carrera salga de verdad
    try:
        for t in threads:
            t.start()
        for t in threads:
            t.join()
    finally:
        sys.setswitchinterval(before)
    assert errors == []


def test_reading_many_long_notifications_stays_within_budget(tmp_path):
    inbox = Inbox(Config(), now=lambda: TS)
    for i in range(60):
        inbox.ingest(Notification("wa", f"chat{i}", "x" * 1000, str(i), TS + timedelta(minutes=i)))
    out = _tools(tmp_path, inbox)["read_notifications"].fn()
    assert len(out) < 14_000
    assert "chat59" in out and "chat0:" not in out   # se quedan las más recientes
    assert "no caben" in out


def test_actions_done_before_claude_fails_are_remembered():
    class FailsAfterTool(FakeClient):
        def _create(self, **kw):
            if not self.replies:
                raise ConnectionError("sin red")
            return super()._create(**kw)

    t = Tool("set_reminder", "x", {"type": "object", "properties": {}}, lambda: "Recordatorio creado.")
    client = FailsAfterTool(tool("set_reminder"))
    agent = Agent(client, [t], Config())
    agent.handle("recuérdame el agua")
    client.replies = [text("ok")]
    agent.handle("¿quedó?")
    assert "Recordatorio creado." in str(client.calls[-1]["messages"])


def test_forget_refuses_a_fragment_that_would_wipe_everything(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    store.add_memory("le gusta el café")
    store.add_memory("vive en Toluca")
    forget = {t.name: t for t in memory_tools(store)}["forget"].fn
    forget(text="e")
    assert len(store.memories()) == 2


def test_connector_ids_cannot_escape_their_url(tmp_path):
    bad = "../../drafts"
    for fn in (GoogleConnector(str(tmp_path / "no.json")).gmail_read,
               GoogleConnector(str(tmp_path / "no.json")).drive_read,
               NotionConnector("t", "p").read):
        try:
            fn(bad)
        except ValueError:
            continue
        raise AssertionError(f"{fn.__name__} aceptó «{bad}»")


def test_reminder_survives_a_hub_restart_until_the_phone_takes_it(tmp_path):
    path = str(tmp_path / "a.db")

    def hub():
        outbox = Outbox()
        sched = Scheduler(Store(path), lambda r, done: outbox.push({"type": "speak", "text": r.text}, on_delivered=done))
        return sched, outbox

    sched, outbox = hub()
    sched.schedule("agua", TS)
    assert sched.tick(TS) == 1
    assert sched.tick(TS) == 0   # encolado: no se repite cada 15 s
    sched, outbox = hub()        # reinicio antes de que el teléfono preguntara
    assert sched.tick(TS) == 1
    assert [c["text"] for c in outbox.pop_all()] == ["agua"]
    assert hub()[0].tick(TS) == 0   # ya entregado
