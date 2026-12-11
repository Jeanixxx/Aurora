from fastapi.testclient import TestClient

from aurora.agent import Agent
from aurora.tools import build_tools
from aurora.api import create_app
from aurora.calendar import FakeCalendar
from aurora.config import Config
from aurora.connectors import ConnectorStatus
from aurora.inbox import Inbox
from aurora.outbox import Outbox
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.store import Store
from tests.test_agent import FakeClient


class Fake:
    id, name = "notion", "Notion"

    def status(self):
        return ConnectorStatus("notion", "Notion", "on", "Conectado")

    def tools(self):
        return []


class Broken(Fake):
    id, name = "x", "Roto"

    def status(self):
        raise RuntimeError("boom")


def make(tmp_path, connectors, token=None):
    cfg, outbox = Config(), Outbox()
    inbox = Inbox(cfg)
    gate = ReplyGate(lambda c, t: None)
    sched = Scheduler(Store(str(tmp_path / "a.db")), lambda r, done: None)
    agent = Agent(FakeClient(), build_tools(sched, inbox, FakeCalendar(), gate), cfg)
    return TestClient(create_app(agent, inbox, gate, outbox, token=token, connectors=connectors))


def test_connectors_endpoint_lists_status_and_requires_token(tmp_path):
    c = make(tmp_path, [Fake()], token="s")
    assert c.get("/connectors").status_code == 401
    r = c.get("/connectors", headers={"Authorization": "Bearer s"})
    assert r.json() == [{"id": "notion", "name": "Notion", "state": "on", "detail": "Conectado"}]


def test_connectors_endpoint_survives_a_connector_that_raises(tmp_path):
    r = make(tmp_path, [Broken(), Fake()]).get("/connectors")
    assert r.status_code == 200
    assert r.json()[0]["state"] == "off" and r.json()[1]["state"] == "on"
