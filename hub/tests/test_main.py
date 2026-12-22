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
    app = build_app(str(tmp_path / "a.db"))
    c = TestClient(app, client=("192.168.1.20", 50000))   # el teléfono en la red de la casa
    h = {"Authorization": "Bearer contrasena-larga"}
    assert c.get("/ping", headers=h).json() == {"ok": True}
    names = {x["id"]: x["state"] for x in c.get("/connectors", headers=h).json()}
    assert names == {"notion": "warn", "google": "warn"}
    # 0.28: por omisión, desde una dirección pública no contesta (ni con la contraseña)
    assert TestClient(app, client=("52.14.20.9", 50000)).get("/ping", headers=h).status_code == 403
    assert TestClient(app, client=("100.101.102.103", 50000)).get("/ping", headers=h).status_code == 200   # Tailscale


def test_solo_red_can_be_turned_off(monkeypatch, tmp_path):
    from fastapi.testclient import TestClient

    monkeypatch.setenv("AURORA_TOKEN", "contrasena-larga")
    monkeypatch.setenv("ANTHROPIC_API_KEY", "sk-test")
    monkeypatch.setenv("GOOGLE_TOKEN_FILE", str(tmp_path / "nope.json"))
    monkeypatch.setenv("AURORA_SOLO_RED", "0")
    c = TestClient(build_app(str(tmp_path / "a.db")), client=("52.14.20.9", 50000))
    assert c.get("/ping", headers={"Authorization": "Bearer contrasena-larga"}).status_code == 200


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
