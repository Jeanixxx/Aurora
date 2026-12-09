import pytest

from aurora.main import build_app


def test_missing_token_gives_clear_message(monkeypatch, tmp_path):
    monkeypatch.delenv("AURORA_TOKEN", raising=False)
    with pytest.raises(SystemExit, match="AURORA_TOKEN"):
        build_app(str(tmp_path / "a.db"))


def test_missing_api_key_gives_clear_message(monkeypatch, tmp_path):
    monkeypatch.setenv("AURORA_TOKEN", "contrasena-larga")
    monkeypatch.delenv("ANTHROPIC_API_KEY", raising=False)
    with pytest.raises(SystemExit, match="ANTHROPIC_API_KEY"):
        build_app(str(tmp_path / "a.db"))


def test_app_builds_and_serves_ping_and_connectors(monkeypatch, tmp_path):
    from fastapi.testclient import TestClient

    monkeypatch.setenv("AURORA_TOKEN", "contrasena-larga")
    monkeypatch.setenv("ANTHROPIC_API_KEY", "sk-test")
    monkeypatch.delenv("NOTION_TOKEN", raising=False)
    monkeypatch.setenv("GOOGLE_TOKEN_FILE", str(tmp_path / "nope.json"))
    c = TestClient(build_app(str(tmp_path / "a.db")))
    h = {"Authorization": "Bearer contrasena-larga"}
    assert c.get("/ping", headers=h).json() == {"ok": True}
    names = {x["id"]: x["state"] for x in c.get("/connectors", headers=h).json()}
    assert names == {"notion": "warn", "google": "warn"}


def test_weak_token_is_refused(monkeypatch, tmp_path):
    monkeypatch.setenv("AURORA_TOKEN", "123")
    monkeypatch.setenv("ANTHROPIC_API_KEY", "sk-test")
    with pytest.raises(SystemExit, match="muy corta"):
        build_app(str(tmp_path / "a.db"))


def test_non_ascii_token_is_refused_because_it_cannot_travel_in_a_header(monkeypatch, tmp_path):
    monkeypatch.setenv("AURORA_TOKEN", "contraseña-larga")
    monkeypatch.setenv("ANTHROPIC_API_KEY", "sk-test")
    with pytest.raises(SystemExit, match="sin acentos"):
        build_app(str(tmp_path / "a.db"))
