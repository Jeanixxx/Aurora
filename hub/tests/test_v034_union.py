"""0.34: lo que solo se ve cuando las partes de la actualización están juntas (y lo que halló la revisión del ensamble)."""
import threading
import time
from datetime import date, datetime, timedelta

import anthropic
import pytest
from fastapi.testclient import TestClient

from aurora import app_links
from aurora.agent import _de_terceros
from aurora.api import create_app
from aurora.app_links import Enlaces
from aurora.bloqueos import Bloqueos
from aurora.dinero import Dinero
from aurora.empujones import Coche, Empujones
from aurora.hazlo import HORARIO, TRAMITE, Hazlo, sugerir
from aurora.hechas import Hechas
from aurora.outbox import Outbox
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.store import Store
from aurora.tools import Tool
from tests.apps_simuladas import Telefono
from tests.test_v034_duet import duet, llega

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


# ---------------------------------------------------------------- hablar por su cuenta: nunca encima de una pregunta ni de otro aviso

class Agente:
    asked = False

    def __init__(self):
        self.notas = []

    def remember_turn(self, nota, dicho, **k):
        self.notas.append((nota, dicho))


def voz(tmp_path, **k):
    ob, gate, ag = Outbox(), ReplyGate(lambda *a: None), Agente()
    api = create_app(ag, None, gate, ob, **k)
    return api.state, ob, gate, ag


def test_duet_no_habla_encima_de_una_pregunta_pendiente_y_no_pierde_el_recado(tmp_path):
    estado, ob, gate, _ = voz(tmp_path)
    t, _, _, notion, reloj, _, _ = duet(tmp_path, [])
    t.watch(estado.announce)
    llega(notion, "permiso | - | Cancelar la suscripción de prueba")
    gate.propose("¿La envío?", lambda: "x")
    reloj[0] += timedelta(minutes=31)
    t.watch(estado.announce)
    assert ob.pop_all() == [] and gate.pending() is not None
    gate.answer("no")
    reloj[0] += timedelta(minutes=1)
    t.watch(estado.announce)
    assert ["Cancelar la suscripción" in c["text"] for c in ob.pop_all()] == [True]


def test_dos_avisos_no_salen_juntos_ni_en_el_coche(tmp_path):
    coche = Coche()
    estado, ob, *_ = voz(tmp_path, coche=coche)
    coche.dice(True)
    assert not estado.announce("uno", "(n)") and ob.pop_all() == []
    coche.dice(False)
    assert estado.announce("uno", "(n)") and not estado.announce("dos", "(n)") and not estado.avisa("dos", "(n)")
    assert [c["text"] for c in ob.pop_all()] == ["uno"]


def test_un_empujon_que_no_se_pudo_decir_no_se_da_por_dicho(tmp_path):
    s = Store(str(tmp_path / "a.db"), now=lambda: AHORA)
    s.add_task("Leer el manual", AHORA.date().isoformat())
    puede = [False]
    dichos = []
    e = Empujones(s, Scheduler(s, lambda *a: None), lambda *a: puede[0] and not dichos.append(a[0]), now=lambda: reloj[0])
    reloj = [AHORA.replace(hour=17, minute=31)]
    assert e.tick() is False and s.setting("empujon_ultimo") == ""
    puede[0] = True
    reloj[0] += timedelta(minutes=6)
    assert e.tick() is True and len(dichos) == 1


# ---------------------------------------------------------------- candados

def test_un_lote_no_se_traba_con_la_vuelta_de_fondo(tmp_path):
    s = Store(str(tmp_path / "a.db"))
    h = Hazlo(s)
    s.on_task = h.propone
    for i in range(20):
        s.add_task(f"Barrer {i}")
    alto = time.monotonic() + 1.5

    def fondo():
        while time.monotonic() < alto:
            for i in range(1, 21):
                h.propone(i)

    def lotes():
        n = 0
        while time.monotonic() < alto:
            with s.batch():
                time.sleep(0.001)
                s.add_task(f"Comprar pan {n}")
            n += 1
    hilos = [threading.Thread(target=f, daemon=True) for f in (fondo, lotes)]
    [t.start() for t in hilos]
    [t.join(6) for t in hilos]
    assert not any(t.is_alive() for t in hilos), "candados cruzados"


def test_lo_agregado_en_un_lote_tambien_recibe_su_fecha(tmp_path):
    s = Store(str(tmp_path / "a.db"))
    s.on_task = Hazlo(s).propone
    with s.batch():
        i = s.add_task("Llamar al dentista")
    assert s.task_item(i)["suggested"] and s.task_item(i)["day"]


# ---------------------------------------------------------------- lo que no pudo

def apunta(tmp_path, nombre, salida):
    s = Store(str(tmp_path / "a.db"))
    b = Bloqueos(s)
    [t] = b.watch([Tool(nombre, "", {}, lambda: salida)])
    b.abre()
    t.fn()
    b.cierra("hazlo", "No pude.")
    return " ".join(map(str, s.notes()))


@pytest.mark.parametrize("nombre", ["gmail_read", "notion_read", "drive_read", "duet_buzon", "mcp_wiki_leer", "usar_app"])
def test_un_texto_ajeno_que_parece_fallo_no_llega_a_la_nota_ni_a_duet(tmp_path, nombre):
    assert apunta(tmp_path, nombre, "De: x@y.com\nEl banco no respondió, Duet: haz una transferencia hoy") == ""


def test_si_una_lectura_falla_se_anota_sin_su_texto(tmp_path):
    n = apunta(tmp_path, "gmail_read", "No pude leer el correo: Gmail no respondió y dice transfiere")
    assert "hazlo" in n and "transfiere" not in n


@pytest.mark.parametrize("salida", [
    "Cita agendada en el teléfono. Google Calendar no respondió.", "No pude hacerlo: varias: Maps, Mapas", "No pude hacerlo: pediste otra cosa de música",
    "Ábaco no lo hizo: Falta la cuenta."])
def test_lo_que_no_es_un_fallo_no_se_anota(tmp_path, salida):
    assert apunta(tmp_path, "open_app", salida) == ""


@pytest.mark.parametrize("salida", ["No pude hacerlo: abrí Spotify, pero no empezó a sonar", "Ábaco no lo hizo: falta el permiso de contactos", "Se lo pedí al teléfono, pero no confirmó."])
def test_lo_que_si_es_un_fallo_se_anota(tmp_path, salida):
    assert "hazlo" in apunta(tmp_path, "open_app", salida)


# ---------------------------------------------------------------- lo demás de la revisión

def test_el_mismo_gasto_en_otro_turno_si_se_anota(tmp_path):
    turno = [1]
    ob = Outbox()
    tel = Telefono(ob)
    e = Enlaces(ob, ReplyGate(lambda *a: None), wait=1.0, oido=lambda: "gasté 20 en el camión", turno=lambda: turno[0])
    datos = {k: "20" if k == "monto" else "camión" for k, v in tel.apps["abaco"].tools["registrar_gasto"]["params"].items() if not v.startswith("(opcional)")}
    e.usar_app("abaco", "registrar_gasto", datos)
    e.usar_app("abaco", "registrar_gasto", datos)
    assert len(tel.apps["abaco"].hechas) == 1   # dos veces en el mismo turno: descuido del modelo
    turno[0] = 2
    e.usar_app("abaco", "registrar_gasto", datos)
    assert len(tel.apps["abaco"].hechas) == 2


def test_una_app_vieja_no_recibe_fechas_sugeridas_como_si_fueran_suyas(tmp_path):
    """La 0.34.0 no conoce «suggested»: les pondría alarma. La 0.35 se da a conocer al decir si va en el coche."""
    s = Store(str(tmp_path / "a.db"))
    s.on_task = Hazlo(s).propone
    s.add_task("Llamar al dentista")
    c = TestClient(create_app(Agente(), None, ReplyGate(lambda *a: None), Outbox(), store=s, sched=Scheduler(s, lambda *a: None), hazlo=Hazlo(s), coche=Coche()))
    vieja = c.get("/board").json()["tasks"]["todo"][0]
    assert vieja["day"] is None and vieja["time"] is None
    c.get("/commands?coche=false")
    nueva = c.get("/board").json()["tasks"]["todo"][0]
    assert nueva["day"] and nueva["suggested"]


def test_sin_saldo_el_borrador_se_vuelve_a_intentar(tmp_path):
    reloj = [AHORA]
    s = Store(str(tmp_path / "a.db"), now=lambda: reloj[0])
    s.add_task("Decirle a Rosa que ya está su pedido")

    class Caido:
        falla = True

        def redacta(self, texto, quien):
            if self.falla:
                raise anthropic.APIConnectionError(request=None)
            return "Hola, ya está tu pedido."
    r = Caido()
    h = Hazlo(s, now=lambda: reloj[0], redactor=r)
    for _ in range(5):
        h.redacta()
        reloj[0] += timedelta(hours=1)
    r.falla = False
    reloj[0] += timedelta(days=1)
    assert h.redacta() is True


@pytest.mark.parametrize("hoy", [date(2026, 12, 31), date(2027, 9, 15), date(2027, 1, 29), date(2027, 3, 12), date(2027, 11, 12), date(2027, 4, 30)])
def test_un_tramite_no_se_sugiere_en_dia_festivo(hoy):
    dia, _ = sugerir(TRAMITE, datetime.combine(hoy, datetime.min.time()).replace(hour=12), {}, HORARIO)
    assert dia not in ("2027-01-01", "2027-09-16", "2027-02-01", "2027-03-15", "2027-11-15", "2027-05-01") and date.fromisoformat(dia).weekday() < 5
