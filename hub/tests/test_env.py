import os

from aurora.env import load_env


def test_load_env_reads_values_ignores_comments_and_never_overrides(tmp_path, monkeypatch):
    f = tmp_path / ".env"
    f.write_text('# comentario\n\nAURORA_TOKEN="una contraseña larga"\nNOTION_TOKEN=abc123\nYA_DEFINIDA=nueva\nbasura sin igual\n')
    monkeypatch.delenv("AURORA_TOKEN", raising=False)
    monkeypatch.delenv("NOTION_TOKEN", raising=False)
    monkeypatch.setenv("YA_DEFINIDA", "la de la terminal")
    assert load_env(str(f)) == 2
    assert os.environ["AURORA_TOKEN"] == "una contraseña larga" and os.environ["NOTION_TOKEN"] == "abc123"
    assert os.environ["YA_DEFINIDA"] == "la de la terminal"


def test_load_env_without_file_is_fine(tmp_path):
    assert load_env(str(tmp_path / "nada.env")) == 0
