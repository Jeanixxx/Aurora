"""0.34: lo que solo se ve cuando las partes de la actualización están juntas."""
from aurora import app_links
from aurora.agent import _de_terceros
from aurora.hechas import Hechas
from aurora.store import Store


def test_olvida_todo_tambien_borra_lo_que_contestaron_las_apps(tmp_path):
    s = Store(str(tmp_path / "a.db"))
    h = Hechas(s)
    h.anota("abaco", "x1", "Agregué Gimnasio, $100 al mes.")
    s.forget_everything()
    assert h.todas() == [] and Hechas(s).todas() == [] and "Gimnasio" not in (s.setting("ordenes_en_apps") or "")


def test_escribir_en_una_app_propia_no_cuenta_como_texto_ajeno(monkeypatch):
    """Si contara, la segunda orden del mismo turno («y también…») volvería a preguntar."""
    monkeypatch.setitem(app_links._CONOCIDAS, "abaco", {"crear_meta": True, "ver_metas": False})
    assert not _de_terceros([("usar_app", {"app": "abaco", "herramienta": "crear_meta"}), ("apps_conectadas", {})])
    assert _de_terceros([("usar_app", {"app": "abaco", "herramienta": "ver_metas"})])
