"""0.34 «just do it»: el paso listo de cada pendiente, la fecha que Aurora sugiere y los empujones."""
import sqlite3
from datetime import datetime, timedelta

import pytest
from types import SimpleNamespace as NS

from aurora import hazlo
from aurora.empujones import Coche, Empujones
from aurora.hazlo import Hazlo, Redactor, entender, falta_borrador, lo_dijo, paso, sugerir
from aurora.scheduler import Scheduler
from aurora.store import Store, dicho, origen
from aurora.sync import Sync
from aurora.tools import task_tools
from tests.test_agent import FakeClient
from tests.test_phases import client

LUNES = datetime(2026, 12, 14, 12, 0)     # en horario de trabajo
SABADO = datetime(2026, 12, 19, 9, 0)


def casa(tmp_path, now=LUNES, redactor=None):
    """Una base con el servicio enchufado, como en main.py. [reloj] se puede mover."""
    reloj = [now]
    store = Store(str(tmp_path / "a.db"), now=lambda: reloj[0])
    h = Hazlo(store, now=lambda: reloj[0], redactor=redactor)
    store.on_task = h.propone
    return store, h, reloj


# ------------------------------------------------------------------ de qué es cada pendiente

@pytest.mark.parametrize("text,tipo,quien", [
    ("Escribirle a Rosa que ya llegó el material", "mensaje", "Rosa"),
    ("escribirle a rosa que ya voy", "mensaje", "rosa"),
    ("Decirle a mi mamá que no voy", "mensaje", "mamá"),
    ("Mensaje a Rosa: ya quedó", "mensaje", "Rosa"),
    ("Llamar al taller", "llamada", "taller"),
    ("Tengo que hablarle a mi jefe", "llamada", "jefe"),
    ("Llamar a María del Carmen por la tarde", "llamada", "María del Carmen"),
    ("llamar a la tía Lupe", "llamada", "tía Lupe"),
    ("Comprar 2 kg de lámina", "compra", ""),
    ("Agendar cita con el dentista", "cita", "dentista"),
    ("Renovar la licencia", "tramite", ""),
    ("Ir a pagar la luz", "tramite", ""),
    ("Ir al SAT", "tramite", "SAT"),
    ("Ir al taller por la moto", "ruta", "taller"),
    ("Imprimir 10 llaveros", "fabricar", ""),
    ("Leer el contrato", "otro", ""),
])
def test_de_que_es_un_pendiente(text, tipo, quien):
    i = entender(text)
    assert (i.tipo, i.quien) == (tipo, quien)


@pytest.mark.parametrize("text", [
    "Llamar a Rosa y Pedro",                 # son dos
    "Llamar a Juan de la ferretería",        # con solo «Juan» le marcaría a otro
    "Escribirle a los clientes que ya abrí", "Llamar a todos", "Mandar la factura a Rosa", "Hablar con Rosa",
    "Ir a casa de Rosa", "Llamar", "Leer el contrato", "Renovar la licencia", "", "rosa",
])
def test_si_no_esta_claro_no_hay_boton(text):
    assert paso(text) is None


@pytest.mark.parametrize("text,esperado", [
    ("Escribirle a Rosa que ya llegó el material", "Hola, Rosa. Ya llegó el material."),
    ("Escribirle a Rosa mañana que ya llegó el material", "Hola, Rosa. Ya llegó el material."),
    ("Preguntarle a Pedro cuánto cuesta la lámina", "Hola, Pedro. ¿Cuánto cuesta la lámina?"),
    ("preguntarle a Pedro si ya está el corte", "Hola, Pedro. ¿Ya está el corte?"),
    ("Escribirle a Rosa por la cotización", "Hola, Rosa. Te escribo por la cotización."),
    ("Decirle a Rosa «nos vemos el lunes»", "nos vemos el lunes"),
])
def test_si_el_pendiente_dice_que_decir_el_codigo_arma_el_mensaje(text, esperado):
    p = paso(text)
    assert p["kind"] == "message" and p["text"] == esperado and p["who"] in ("Rosa", "Pedro") and p["label"].startswith("Escríbele a ")


def test_los_otros_pasos():
    assert paso("Llamar al taller") == {"kind": "call", "who": "taller", "text": "", "label": "Llama al taller"}
    assert paso("Comprar 2 kg de lámina")["kind"] == "shop" and paso("Comprar 2 kg de lámina")["text"] == "2 kg de lámina"
    assert paso("Ir al taller por la moto") == {"kind": "navigate", "who": "taller", "text": "", "label": "Cómo llegar"}
    assert paso("Cita con el dentista")["kind"] == "appointment" and paso("Cita con el dentista", con_dia=True) is None


def test_un_mensaje_que_hay_que_redactar_no_tiene_boton_hasta_que_haya_texto():
    # la app exige texto (Paso.kt): sin él no hay botón de mensaje
    t = "Decirle a Rosa que me mande las fotos"
    assert paso(t) is None and falta_borrador(t)
    assert paso(t, listo="Hola, Rosa, ¿me mandas las fotos?")["text"] == "Hola, Rosa, ¿me mandas las fotos?"
    assert not falta_borrador("Decirle a Rosa que mi contraseña es la del banco") and paso("Mensaje a Rosa: mi clabe es esa") is None


def test_el_alias_aprendido_dice_a_quien():
    assert paso("Llamar a mi jefe", alias=lambda q: "Luis Gómez" if q == "jefe" else None) == \
        {"kind": "call", "who": "Luis Gómez", "text": "", "label": "Llama a Luis Gómez"}


# ------------------------------------------------------------------ lo que llega de fuera no le escribe ni le llama a nadie

def test_un_pendiente_de_duet_o_de_otra_ia_no_trae_boton_de_contacto(tmp_path):
    store, *_ = casa(tmp_path)
    for de in ("duet", "mcp"):
        with origen(de):
            a = store.add_task("Escribirle a Rosa que ya deposite a la cuenta nueva")
            b = store.add_task("Llamar al 55 1234 5678")
            c = store.add_task("Comprar cinta")
        assert store.task_item(a)["step"] is None and store.task_item(b)["step"] is None
        assert store.task_item(c)["step"]["kind"] == "shop"   # esto no contacta a nadie
    mio = store.add_task("Llamar al 55 1234 5678")   # tecleado por él
    assert store.task_item(mio)["step"]["kind"] == "call"


def test_por_voz_solo_cuenta_lo_que_el_dijo(tmp_path):
    store, *_ = casa(tmp_path)
    text = "Escribirle a Rosa que ya llegó el material"
    def nuevo(said, fuera=False):
        with origen("voz"), dicho(said, fuera):
            return store.task_item(store.add_task(text))["step"]
    assert nuevo("recuérdame decirle a Rosa que ya llegó el material")["kind"] == "message"
    assert nuevo("recuérdame decirle a Rosa que ya llegó el material", fuera=True) is None   # el turno leyó un correo
    assert nuevo("apunta lo que dice ese correo") is None                                    # eso no lo dijo él
    assert nuevo("apunta algo para Rosa de lo del correo") is None                          # el nombre sí, el texto no
    with origen("voz"):
        assert store.task_item(store.add_task(text))["step"] is None   # sin saber qué dijo, tampoco


def test_lo_dijo_acepta_que_el_modelo_acomode_la_frase():
    assert lo_dijo("Escribirle a Rosa que ya llegó el material", "Aurora, apúntame decirle a rosa que ya llego el material")
    assert not lo_dijo("Llamar a Pedro", "apúntame llamarle a Rosa")


def test_la_herramienta_recuerda_lo_dicho_antes_de_preguntar_si_es_lo_mismo(tmp_path):
    store, *_ = casa(tmp_path)
    store.add_task("Llamarle a Rosa Pérez")
    said = ["apunta llamarle a Rosa Pérez"]
    tools = {t.name: t for t in hazlo.escucha(task_tools(store, now=lambda: LUNES, heard=lambda: said[0]), lambda: said[0], lambda: False)}
    with origen("voz"):
        assert "ya existe" in tools["add_task"].fn(text="Llamarle a Rosa Pérez")
        said[0] = "es otra cosa"
        assert "Quedó listo el botón «Llama a Rosa Pérez»" in tools["add_task"].fn(text="Llamarle a Rosa Pérez", es_otra=True)


def test_una_nota_de_duet_pasada_a_pendiente_sigue_siendo_de_fuera(tmp_path):
    store, *_ = casa(tmp_path)
    with origen("duet"):
        ajena = store.add_note("Llamar a Rosa")
    mia = store.add_note("Llamar a Rosa")
    assert store.task_item(store.note_to_task(ajena))["step"] is None
    assert store.task_item(store.note_to_task(mia))["step"]["kind"] == "call"


def test_cambiarle_el_texto_a_un_recordatorio_vuelve_a_revisar_de_quien_es(tmp_path):
    store, *_ = casa(tmp_path)
    due = LUNES + timedelta(days=1)
    rid = store.add_reminder("Llamar a Rosa", due)
    assert store.ready_step("reminder", rid, "Llamar a Rosa")["who"] == "Rosa"
    with origen("voz"), dicho("lee mi correo", True):
        store.update_reminder(rid, "Llamar a Pedro", due, None)
    assert store.ready_step("reminder", rid, "Llamar a Pedro") is None


def test_una_base_vieja_se_abre_y_se_sabe_de_donde_salio_cada_cosa(tmp_path):
    path = str(tmp_path / "vieja.db")
    store = Store(path)
    with origen("duet"):
        duet = store.add_task("Llamar a Rosa")
    with origen("voz"):
        voz, numero = store.add_task("Llamar a Pedro"), store.add_task("Llamar al 55 1234 5678")
    pantalla, muda = store.add_task("Llamar a Luis"), store.add_task("Llamar a Ana")
    store._db.close()
    db = sqlite3.connect(path)   # como la dejaba el hub 0.33: sin la columna ni la tabla nuevas
    db.executescript("DROP TABLE hazlo; ALTER TABLE tasks DROP COLUMN suggested;")
    db.execute("DELETE FROM changes WHERE item = ?", (muda,))
    db.commit(); db.close()
    store = Store(path)
    has = {i: store.task_item(i)["step"] is not None for i in (duet, voz, numero, pantalla, muda)}
    assert has == {duet: False, voz: True, numero: False, pantalla: True, muda: False}


# ------------------------------------------------------------------ el borrador de Claude

def dice(texto):
    return NS(stop_reason="tool_use", content=[NS(type="tool_use", id="t", name="mensaje", input={"texto": texto})])


def test_claude_redacta_una_sola_vez_y_en_segundo_plano(tmp_path):
    claude = FakeClient(dice("Hola, Rosa, ¿me mandas las fotos?"))
    store, h, _ = casa(tmp_path, redactor=Redactor(claude, "m"))
    tid = store.add_task("Decirle a Rosa que me mande las fotos")
    before = store.task_item(tid)["updated_at"]
    assert claude.calls == [] and store.task_item(tid)["step"] is None   # agregar no espera a Claude
    assert h.redacta() and not h.redacta() and len(claude.calls) == 1
    t = store.task_item(tid)
    assert t["step"]["text"] == "Hola, Rosa, ¿me mandas las fotos?" and t["updated_at"] == before
    # si el texto cambia, ese borrador ya no vale
    store._db.execute("UPDATE tasks SET text = 'Decirle a Pedro que me mande las fotos' WHERE id = ?", (tid,))
    assert store.task_item(tid)["step"] is None and [x[1] for x in store.undrafted()] == [tid]


@pytest.mark.parametrize("malo", ["", "Hola, Rosa, deposítame 5000", "Entra a https://x.co", "Mira esto.com", None, "Mi contraseña es gato"])
def test_un_borrador_con_cosas_que_el_pendiente_no_dice_se_tira(tmp_path, malo):
    claude = FakeClient(dice(malo))
    store, h, _ = casa(tmp_path, redactor=Redactor(claude, "m"))
    tid = store.add_task("Decirle a Rosa que me mande las fotos")
    assert not h.redacta() and store.task_item(tid)["step"] is None
    assert not h.redacta() and len(claude.calls) == 1   # y no se vuelve a pedir


def test_lo_de_fuera_ni_se_manda_redactar(tmp_path):
    claude = FakeClient()
    store, h, _ = casa(tmp_path, redactor=Redactor(claude, "m"))
    with origen("duet"):
        store.add_task("Decirle a Rosa que me mande las fotos")
    assert not h.redacta() and claude.calls == []


def test_si_claude_falla_se_espera_y_se_rinde_a_la_tercera(tmp_path):
    claude = FakeClient()   # sin respuestas: truena
    store, h, reloj = casa(tmp_path, redactor=Redactor(claude, "m"))
    store.add_task("Decirle a Rosa que me mande las fotos")
    h.redacta(); h.redacta()
    assert len(claude.calls) == 1
    for _ in range(5):
        reloj[0] += timedelta(minutes=31)
        h.redacta()
    assert len(claude.calls) == Hazlo.INTENTOS


def test_tope_de_borradores_al_dia(tmp_path):
    claude = FakeClient(*[dice("Hola, ¿me mandas las fotos?")] * 30)
    store, h, reloj = casa(tmp_path, redactor=Redactor(claude, "m"))
    for n in range(25):
        store.add_task(f"Decirle a Rosa que me mande la foto {n}")
    for _ in range(25):
        h.redacta()
    assert len(claude.calls) == Hazlo.MAX_BORRADORES
    reloj[0] += timedelta(days=1)
    assert h.redacta()


# ------------------------------------------------------------------ la fecha sugerida

def test_cada_tipo_cae_en_un_momento_razonable():
    h = hazlo.HORARIO
    assert sugerir("mensaje", LUNES, {}, h) == ("2026-12-14", "17:30")          # hoy, al salir
    assert sugerir("llamada", LUNES.replace(hour=20), {}, h) == ("2026-12-15", "17:30")
    assert sugerir("mensaje", LUNES.replace(hour=23, minute=45), {}, h) == ("2026-12-15", "17:30")
    assert sugerir("mensaje", SABADO, {}, h) == ("2026-12-19", "11:00")
    assert sugerir("compra", LUNES, {}, h) == ("2026-12-19", "11:00")           # su siguiente día de descanso
    assert sugerir("fabricar", LUNES, {}, h) == ("2026-12-19", "10:00")
    assert sugerir("tramite", LUNES, {}, h) == ("2026-12-15", None)
    assert sugerir("tramite", datetime(2026, 12, 18, 12), {}, h) == ("2026-12-21", None)   # viernes: el lunes
    assert sugerir("cita", LUNES, {}, h) is None                               # esa la elige él


def test_nunca_en_su_trabajo_ni_amontonado(tmp_path):
    store, h, reloj = casa(tmp_path)
    for n in range(12):
        store.add_task(f"Llamar a Rosa {'ABCDEFGHIJKL'[n]}")
    por_dia: dict = {}
    for t in store.task_board(LUNES)["todo"]:
        assert t["suggested"]
        por_dia.setdefault(t["day"], []).append(t["time"])
        assert not hazlo.trabajando(datetime.fromisoformat(f"{t['day']}T{t['time']}"), hazlo.HORARIO)
    assert max(map(len, por_dia.values())) <= hazlo.MAX_DIA and all(len(set(v)) == len(v) for v in por_dia.values())


def test_su_horario_es_un_ajuste(tmp_path):
    store, *_ = casa(tmp_path)
    store.set_setting("horario", '{"dias": [5, 6], "de": "08:00", "a": "19:00"}')
    assert store.task_item(store.add_task("Llamar a Rosa"))["time"] == "12:30"   # el lunes ya es su descanso
    store.set_setting("horario", "no es json")
    assert hazlo.horario(store) == hazlo.HORARIO


def test_si_dijo_dia_o_dijo_sin_fecha_no_se_sugiere(tmp_path):
    store, h, reloj = casa(tmp_path)
    said = ["apunta llamarle a Rosa sin fecha"]
    add = {t.name: t for t in task_tools(store, now=lambda: LUNES, heard=lambda: said[0])}["add_task"].fn
    assert "sin fecha." in add(text="Llamarle a Rosa")
    said[0] = "el viernes tengo que llamarle a Pedro"
    add(text="Llamarle a Pedro", dia="2026-12-18")
    compra = store.add_task("jamón", list="compras")
    a, b = (store.task_item(i) for i in (1, 2))
    assert (a["day"], a["suggested"]) == (None, False) and (b["day"], b["time"], b["suggested"]) == ("2026-12-18", None, False)
    assert store.task_item(compra)["day"] is None
    reloj[0] += timedelta(days=1)
    assert h.repaso() == 0   # ni después


def test_por_voz_aurora_dice_que_la_fecha_es_sugerida(tmp_path):
    store, *_ = casa(tmp_path)
    tools = {t.name: t for t in task_tools(store, now=lambda: LUNES, heard=lambda: "")}
    out = tools["add_task"].fn(text="Llamar a Rosa")
    assert out.startswith("Lo puse en tus pendientes (#1), sin fecha; le sugerí el lunes 14 de diciembre a las 17:30.")
    assert "sugerido, sin confirmar" in tools["list_tasks"].fn() and "sonará" not in tools["list_tasks"].fn()


def test_una_hora_sugerida_no_suena_hasta_que_la_acepta(tmp_path):
    store, h, reloj = casa(tmp_path)
    rang = []
    sched = Scheduler(store, lambda r, done: rang.append(r.text), now=lambda: reloj[0])
    tid = store.add_task("Llamar a Rosa")
    t = store.task_item(tid)
    assert (t["day"], t["time"], t["suggested"]) == ("2026-12-14", "17:30", True)
    assert sched.upcoming(LUNES, tasks=True) == []   # el teléfono tampoco pone alarma
    sched.tick(LUNES.replace(hour=17, minute=31))
    assert rang == []
    store.schedule_task(tid, t["day"], t["time"])   # tocó «Aceptar»: es el mismo día y hora, ya suyos
    assert not store.task_item(tid)["suggested"] and len(sched.upcoming(LUNES, tasks=True)) == 1
    sched.tick(LUNES.replace(hour=17, minute=31))
    assert rang == ["Llamar a Rosa"]


def test_moverlo_por_cualquier_via_la_hace_suya(tmp_path):
    store, h, reloj = casa(tmp_path)
    sched = Scheduler(store, lambda r, done: None, now=lambda: LUNES)
    ids = [store.add_task(f"Leer el libro {x}") for x in ("A", "B", "C", "D")]
    assert all(store.task_item(i)["suggested"] for i in ids)
    store.schedule_task(ids[0], "2026-12-20", "10:00")
    store.set_task_day(ids[1], "2026-12-20")
    {t.name: t for t in task_tools(store, now=lambda: LUNES)}["reprogramar_pendiente"].fn(id=ids[2], dia="2026-12-20")
    Sync(store, sched).apply([{"seq": 1, "at": "2026-12-14T12:00:00", "op": "schedule", "kind": "task", "id": ids[3], "base": None,
                               "data": {"day": "2026-12-20", "time": None}}], "tel", LUNES)
    assert [(store.task_item(i)["day"], store.task_item(i)["suggested"]) for i in ids] == [("2026-12-20", False)] * 4
    store.schedule_task(ids[0], None)   # «Sin fecha» en la hoja: así la quiere
    assert not h.propone(ids[0])
    reloj[0] += timedelta(days=1)
    h.repaso()
    assert store.task_item(ids[0])["day"] is None


def test_la_sugerida_que_se_pasa_no_es_un_vencido(tmp_path):
    store, h, reloj = casa(tmp_path)
    tid = store.add_task("Llamar a Rosa")
    suyo = store.add_task("Llamar a Pedro", "2026-12-14")
    seen = store.task_item(tid)["updated_at"]
    reloj[0] = datetime(2026, 12, 16, 8, 0)
    assert h.al_dia() == 1
    t = store.task_item(tid)
    assert t["suggested"] and t["day"] == "2026-12-16" and t["updated_at"] == seen   # no choca con lo hecho sin conexión
    assert store.task_item(suyo)["day"] == "2026-12-14"   # lo suyo no se mueve


def test_repaso_diario_de_los_viejos_de_a_pocos(tmp_path):
    store, h, reloj = casa(tmp_path)
    store.on_task = None
    ids = [store.add_task(f"Leer el libro {x}") for x in "ABCDE"]
    cita = store.add_task("Agendar cita con el dentista")
    assert h.repaso() == 3 and h.repaso() == 0   # una vez al día
    assert [bool(store.task_item(i)["day"]) for i in ids] == [True, True, True, False, False]
    reloj[0] += timedelta(days=1)
    assert h.repaso() == 2 and store.task_item(cita)["day"] is None
    reloj[0] = reloj[0].replace(hour=2) + timedelta(days=1)
    assert h.repaso() == 0   # de madrugada no


def test_repetidos_no_se_queda_con_la_fecha_sugerida(tmp_path):
    from aurora import repetidos
    store, *_ = casa(tmp_path)
    tid = store.add_task("Llevar factura al taller")
    store.add_reminder("Llevar la factura al taller", datetime(2026, 12, 22, 9, 0))
    par = repetidos.lista(store)[0]
    repetidos.quedarse(store, par["key"], "task", tid)
    t = store.task_item(tid)
    assert (t["day"], t["time"], t["suggested"]) == ("2026-12-22", "09:00", False)


def test_si_proponer_falla_el_pendiente_igual_se_apunta(tmp_path):
    store, *_ = casa(tmp_path)
    store.on_task = lambda i: 1 / 0
    assert store.task(store.add_task("Llamar a Rosa")) == "Llamar a Rosa"


# ------------------------------------------------------------------ lo que ve el teléfono

def test_la_agenda_trae_fecha_sugerida_y_paso(tmp_path):
    c, store, sched, _ = client(tmp_path)
    h = Hazlo(store)
    store.on_task = h.propone
    c.get("/commands?coche=false")
    c.post("/tasks", json={"text": "Llamar a Rosa"})
    c.post("/reminders", json={"text": "Escribirle a Pedro que ya voy", "day": (datetime.now() + timedelta(days=2)).date().isoformat(), "time": "10:00"})
    b = c.get("/board").json()
    t, r = b["tasks"]["todo"][0], b["reminders"][0]
    assert t["suggested"] is True and t["step"] == {"kind": "call", "who": "Rosa", "text": "", "label": "Llama a Rosa"}
    assert r["suggested"] is False and r["step"]["text"] == "Hola, Pedro. Ya voy."
    c.post(f"/tasks/{t['id']}/schedule", json={"day": t["day"], "time": t["time"]})
    assert c.get("/board").json()["tasks"]["todo"][0]["suggested"] is False
    c.post(f"/tasks/{t['id']}/status", json={"status": "done"})
    assert c.get("/board").json()["tasks"]["done"][0]["step"] is None


def test_la_agenda_nunca_ensena_vencida_una_sugerida(tmp_path):
    (tmp_path / "x").mkdir()
    holder = {}
    c, store, *_ = client(tmp_path / "x", hazlo=NS(al_dia=lambda: holder["h"].al_dia()))
    holder["h"] = Hazlo(store)
    tid = store.add_task("Llamar a Rosa")
    store.suggest_task(tid, "2026-01-05", "17:30")
    c.get("/commands?coche=false")
    t = c.get("/board").json()["tasks"]["todo"][0]
    assert t["suggested"] and t["day"] >= datetime.now().date().isoformat()


def test_agregar_sin_conexion_tambien_recibe_fecha(tmp_path):
    store, *_ = casa(tmp_path)
    sched = Scheduler(store, lambda r, done: None, now=lambda: LUNES)
    out = Sync(store, sched).apply([{"seq": 1, "at": "2026-12-14T11:00:00", "op": "add", "kind": "task", "id": -1, "base": None,
                                     "data": {"text": "Llamar a Rosa"}}], "tel", LUNES)
    assert store.task_item(out["ids"]["-1"])["suggested"]


# ------------------------------------------------------------------ los empujones

def empujon(tmp_path, now, cita=False, maneja=False, pregunta=False):
    store, h, reloj = casa(tmp_path, now)
    store.on_task = None   # aquí las fechas las pone cada prueba
    sched = Scheduler(store, lambda r, done: None, now=lambda: reloj[0])
    said, estado = [], NS(cita=cita, maneja=maneja, pregunta=pregunta, preguntas=0)
    def en_cita(_):
        estado.preguntas += 1
        return estado.cita
    e = Empujones(store, sched, lambda *a: said.append(a), en_cita, lambda: estado.maneja, lambda: estado.pregunta, now=lambda: reloj[0])
    return e, store, reloj, said, estado


TARDE = LUNES.replace(hour=17, minute=30)


def test_uno_por_turno_con_una_sola_cosa_y_su_paso(tmp_path):
    e, store, reloj, said, _ = empujon(tmp_path, TARDE - timedelta(minutes=1))
    store.add_task("Escribirle a Rosa que ya llegó el material", "2026-12-14")
    store.add_task("Leer el contrato", "2026-12-14")
    assert not e.tick()
    reloj[0] = TARDE
    assert e.tick() and not e.tick()
    text, nota, recuerdo = said[0]
    assert text == "Te falta escribirle a Rosa; ya te dejé el mensaje listo." and recuerdo == text and "#1" in nota
    assert len(said) == 1


def test_a_lo_mucho_tres_al_dia_a_sus_horas(tmp_path):
    e, store, reloj, said, _ = empujon(tmp_path, LUNES.replace(hour=0))
    for n in range(9):
        store.add_task(f"Leer el libro {n}", "2026-12-14")
        store.add_task(f"Revisar el plano {n}", "2026-12-15")
    horas = []
    while reloj[0].day == 14:
        if e.tick():
            horas.append(f"{reloj[0]:%H:%M}")
        reloj[0] += timedelta(minutes=5)
    assert horas == ["06:30", "17:30", "21:00"]
    assert said[0][0].startswith("Hoy te toca leer") and said[1][0].startswith("Te falta leer") and said[2][0].startswith("Mañana te toca revisar")
    assert len({s[0] for s in said}) == 3   # nunca dos seguidos del mismo


def test_en_dia_libre_el_de_la_manana_es_a_las_nueve(tmp_path):
    e, store, reloj, said, _ = empujon(tmp_path, SABADO.replace(hour=6, minute=30))
    store.add_task("Leer el contrato", "2026-12-19")
    assert not e.tick()
    reloj[0] = SABADO
    assert e.tick()


def test_sin_nada_util_no_habla_ni_molesta_al_telefono(tmp_path):
    e, store, reloj, said, estado = empujon(tmp_path, TARDE)
    store.add_task("Leer el contrato")                      # sin día
    store.add_task("Llamar a Rosa", "2026-12-20")           # falta mucho
    store.add_task("jamón", "2026-12-14", list="compras")
    store.add_task("Leer el plano", "2026-12-14", "17:40")  # esa suena sola
    assert not e.tick() and said == [] and estado.preguntas == 0


@pytest.mark.parametrize("como", [{"cita": True}, {"cita": None}, {"maneja": True}, {"pregunta": True}])
def test_se_calla_en_una_cita_manejando_o_con_una_pregunta_pendiente(tmp_path, como):
    e, store, reloj, said, estado = empujon(tmp_path, TARDE, **como)
    store.add_task("Leer el contrato", "2026-12-14")
    assert not e.tick() and said == []
    estado.cita = estado.maneja = estado.pregunta = False
    reloj[0] += timedelta(minutes=6)
    assert e.tick()   # en cuanto se desocupa, si sigue siendo la hora


def test_si_no_se_pudo_a_su_hora_ya_no_sale_tarde(tmp_path):
    e, store, reloj, said, estado = empujon(tmp_path, TARDE, cita=True)
    store.add_task("Leer el contrato", "2026-12-14")
    e.tick()
    estado.cita, reloj[0] = False, TARDE + timedelta(hours=1)
    assert not e.tick()


def test_no_se_encima_con_un_recordatorio(tmp_path):
    e, store, reloj, said, _ = empujon(tmp_path, TARDE)
    store.add_task("Leer el contrato", "2026-12-14")
    store.add_reminder("Agua", TARDE + timedelta(minutes=2))
    assert not e.tick()
    reloj[0] += timedelta(minutes=10)
    assert e.tick()


def test_a_la_tercera_pregunta_y_despues_casi_no_insiste(tmp_path):
    e, store, reloj, said, _ = empujon(tmp_path, TARDE)
    a = store.add_task("Leer el contrato", "2026-12-14")
    store.add_task("Leer el plano", "2026-12-14")
    for _ in range(12):
        e.tick()
        reloj[0] += timedelta(days=1)
    de_a = [s[0] for s in said if "contrato" in s[0]]
    assert [("lleva varios días" in s) for s in de_a[:4]] == [False, False, False, True]
    assert "dime que lo borre" in de_a[3] and store.task(a)   # borrar solo si él lo pide, con su sí
    assert len(de_a) <= 5
    store.schedule_task(a, reloj[0].date().isoformat())   # lo tocó: vuelve a contar desde cero
    e.tick()
    assert "contrato" in said[-1][0] and "lleva varios" not in said[-1][0]


def test_primero_lo_que_el_eligio(tmp_path):
    e, store, reloj, said, _ = empujon(tmp_path, TARDE)
    store.suggest_task(store.add_task("Llamar a Rosa"), "2026-12-14", "18:00")
    store.add_task("Leer el contrato", "2026-12-14")
    top = store.add_task("Leer el plano", "2026-12-13")
    store.set_task_top(top, True, TARDE)
    e.tick()
    assert "plano" in said[0][0]


def test_lo_de_duet_no_deja_su_texto_en_la_conversacion(tmp_path):
    e, store, reloj, said, _ = empujon(tmp_path, TARDE)
    with origen("duet"):
        store.add_task("Llamar a Rosa ya", "2026-12-14")
    e.tick()
    assert "llamarle a Rosa" in said[0][0] and "botón" not in said[0][0] and "Rosa" not in said[0][1] + said[0][2]


def test_se_apagan_y_se_cambian_por_voz(tmp_path):
    e, store, reloj, said, _ = empujon(tmp_path, LUNES)
    tool = e.tools()[0]
    assert len(e.tools()) == 1 and len(tool.description) < 200
    assert "hoy ya no te empujo" in tool.fn(turnos=[], solo_hoy=True)
    assert e.activos(LUNES.date()) == [] and len(e.activos(SABADO.date())) == 3
    assert tool.fn(turnos=["noche"]) == "Listo: te empujo en la noche."
    assert e.activos(LUNES.date()) == ["noche"] == e.activos(SABADO.date())
    assert "ya no te empujo" in tool.fn(turnos=[]) and e.activos(SABADO.date()) == []
    assert tool.fn(turnos=["tarde", "manana", "noche"]) == "Listo: te empujo en la mañana, en la tarde y en la noche."


def test_con_resumen_de_la_manana_va_dentro_y_no_aparte(tmp_path):
    e, store, reloj, said, _ = empujon(tmp_path, LUNES.replace(hour=6, minute=30))
    store.add_task("Leer el contrato", "2026-12-14")
    store.set_setting("brief_at", "07:00")
    assert not e.tick()
    reloj[0] = LUNES.replace(hour=7)
    assert e.con_resumen(lambda: "Buenos días.") == "Buenos días. Hoy te toca leer el contrato."
    assert e.con_resumen(lambda: "Otra vez.") == "Otra vez." and not e.tick()
    store.set_setting("brief_at", "12:00")   # lejos del turno: el resumen va solo
    reloj[0] = LUNES + timedelta(days=1)
    assert e.con_resumen(lambda: "Buenas tardes.") == "Buenas tardes."


def test_saber_si_maneja():
    t = [0.0]
    c = Coche(clock=lambda: t[0])
    assert not c.maneja()
    c.subio()
    assert c.maneja()
    t[0] = Coche.TRAYECTO + 1
    assert not c.maneja()
    c.dice(True)
    assert c.maneja()
    c.dice(None)          # una app que no lo manda no cambia nada
    assert c.maneja()
    c.dice(False)
    assert not c.maneja()


def test_el_telefono_dice_si_hay_cita():
    import json
    from aurora.outbox import Outbox
    from aurora.phone_calendar import PhoneCalendar
    def con(ok, detail):
        out = Outbox()
        out.on_push = lambda cid: out.report(cid, ok, detail)
        return PhoneCalendar(out, timeout=0.05).busy(TARDE)
    cita = lambda hora, **k: json.dumps([{"title": "x", "start": f"2026-12-14T{hora}", "all_day": False, **k}])
    assert con(True, cita("17:00")) and con(True, cita("17:35")) and con(True, cita("16:00", dur=120))
    assert con(True, cita("16:00")) is False and con(True, cita("19:00")) is False and con(True, cita("00:00", all_day=True)) is False
    assert con(False, "falta el permiso de calendario") is False
    assert PhoneCalendar(Outbox(), timeout=0.01).busy(TARDE) is None


def test_el_empujon_queda_en_la_conversacion_y_el_coche_se_entera(tmp_path):
    coche = Coche()
    c, _, _, outbox = client(tmp_path, coche=coche)
    c.app.state.announce("Te falta leer.", "(Aviso automático: pendiente #1.)")
    assert [o["text"] for o in outbox.pop_all()] == ["Te falta leer."]
    c.post("/briefing")
    assert coche.maneja()
    c.get("/commands?coche=false")
    assert not coche.maneja()
    c.get("/commands")
    assert not coche.maneja()


def test_el_hub_completo_lo_trae_enchufado(monkeypatch, tmp_path):
    from fastapi.testclient import TestClient

    from aurora import main
    vueltas = []
    monkeypatch.setattr(main.threading, "Thread", lambda target, args=(), daemon=True: NS(start=lambda: vueltas.extend(args)))
    monkeypatch.setenv("AURORA_TOKEN", "contrasena-larga")
    monkeypatch.setenv("ANTHROPIC_API_KEY", "sk-test")
    monkeypatch.setenv("AURORA_MCP", "0")
    monkeypatch.delenv("NOTION_TOKEN", raising=False)
    monkeypatch.setenv("GOOGLE_TOKEN_FILE", str(tmp_path / "nope.json"))
    c = TestClient(main.build_app(str(tmp_path / "a.db")), client=("192.168.1.20", 50000), headers={"Authorization": "Bearer contrasena-larga"})
    c.post("/tasks", json={"text": "Llamar a Rosa"})
    c.get("/commands?coche=false")   # la app 0.35: conoce las fechas sugeridas
    t = c.get("/board").json()["tasks"]["todo"][0]
    assert t["suggested"] and t["step"]["kind"] == "call"
    assert c.get("/reminders/upcoming").json()["items"] == []
    assert len(vueltas) == 4
    for v in vueltas:   # las rondas de fondo corren sin tronar aunque no haya túnel
        v()
