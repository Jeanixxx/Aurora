import pytest

from aurora.main import build_app


def test_missing_token_gives_clear_message(monkeypatch, tmp_path):
    monkeypatch.delenv("AURORA_TOKEN", raising=False)
    with pytest.raises(SystemExit, match="AURORA_TOKEN"):
        build_app(str(tmp_path / "a.db"))


def test_missing_api_key_gives_clear_message(monkeypatch, tmp_path):
    monkeypatch.setenv("AURORA_TOKEN", "t")
    monkeypatch.delenv("ANTHROPIC_API_KEY", raising=False)
    with pytest.raises(SystemExit, match="ANTHROPIC_API_KEY"):
        build_app(str(tmp_path / "a.db"))


def test_app_builds_and_serves_ping_and_connectors(monkeypatch, tmp_path):
    from fastapi.testclient import TestClient

    monkeypatch.setenv("AURORA_TOKEN", "t")
    monkeypatch.setenv("ANTHROPIC_API_KEY", "sk-test")
    monkeypatch.delenv("NOTION_TOKEN", raising=False)
    monkeypatch.setenv("GOOGLE_TOKEN_FILE", str(tmp_path / "nope.json"))
    c = TestClient(build_app(str(tmp_path / "a.db")))
    h = {"Authorization": "Bearer t"}
    assert c.get("/ping", headers=h).json() == {"ok": True}
    names = {x["id"]: x["state"] for x in c.get("/connectors", headers=h).json()}
    assert names == {"notion": "warn", "google": "warn"}
