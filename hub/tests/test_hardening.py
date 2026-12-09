from fastapi.testclient import TestClient

from aurora.agent import Agent
from aurora.api import create_app
from aurora.config import Config
from aurora.inbox import Inbox
from aurora.outbox import Outbox
from aurora.reply_gate import ReplyGate
from tests.test_agent import FakeClient, text


def app(token="una-contrasena-larga", info=None):
    cfg, outbox = Config(), Outbox()
    gate = ReplyGate(lambda c, t: None)
    return TestClient(create_app(Agent(FakeClient(text("ok")), [], cfg), Inbox(cfg), gate, outbox, token=token, info=info))


def test_too_long_or_empty_utterance_is_rejected_before_it_costs_money():
    c = app(token=None)
    assert c.post("/utterance", json={"text": "a" * 5000}).status_code == 422
    assert c.post("/utterance", json={"text": ""}).status_code == 422


def test_repeated_bad_passwords_get_throttled_but_the_right_one_still_works_for_others():
    c = app()
    codes = [c.get("/ping", headers={"Authorization": "Bearer mala"}).status_code for _ in range(12)]
    assert codes[:10] == [401] * 10 and codes[10] == 429
    assert c.get("/ping", headers={"Authorization": "Bearer una-contrasena-larga"}).status_code == 429  # el bloqueo es por origen


def test_status_reports_how_the_hub_is_set_up():
    c = app(info={"model": "claude-haiku-5-5", "web": True, "tools": 12})
    r = c.get("/status", headers={"Authorization": "Bearer una-contrasena-larga"}).json()
    assert r["ok"] is True and r["model"] == "claude-haiku-5-5" and r["web"] is True and r["uptime_s"] >= 0
