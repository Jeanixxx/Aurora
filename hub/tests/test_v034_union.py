"""0.34: lo que solo se ve cuando las partes de la actualización están juntas."""
from datetime import datetime

from aurora import app_links
from aurora.agent import _de_terceros
from aurora.dinero import Dinero
from aurora.hechas import Hechas
from aurora.outbox import Outbox
from aurora.store import Store

AHORA = datetime(2027, 3, 8, 18, 30)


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


def test_los_avisos_de_dinero_se_callan_mientras_maneja(tmp_path):
    manejando = [True]
    d = Dinero(Outbox(), Store(str(tmp_path / "a.db")), now=lambda: AHORA, maneja=lambda: manejando[0])
    d.avisa = lambda texto, nota: True
    pidio = []
    d.copia = lambda: (pidio.append(1), (None, "nada"))[1]
    d.tick()
    assert not pidio
    manejando[0] = False
    d.tick()
    assert pidio


def test_olvida_todo_borra_tambien_los_avisos_que_ya_no_estan_en_la_cabeza(tmp_path):
    """El buzón en memoria borra los suyos; lo que quedó en la tabla de antes lo borra la base."""
    s = Store(str(tmp_path / "a.db"))
    s._db.execute("INSERT INTO notifications (key, app, chat, text, ts) VALUES ('k', 'com.x', 'Ana', 'hola', '2027-01-01T10:00:00')")
    s.forget_everything()
    assert s._db.execute("SELECT count(*) FROM notifications").fetchone() == (0,)
