"""0.34: contrato v2 de las apps de Jean (qué se hace de una vez, qué se pregunta, deshacer) y una sola puerta para lo de Ábaco."""
import json
import threading
from datetime import datetime, timedelta

import pytest

from aurora.app_links import DIRECTAS, Enlaces, clave_app, clean_args, parse_catalog, trae_texto
from aurora.buscar_apps import busca, palabras
from aurora.hechas import TOPE, Hechas
from aurora.journal import Journal
from aurora.outbox import Outbox
from aurora.phone_tools import phone_tools
from aurora.reply_gate import ReplyGate, say
from aurora.store import Store
from tests.apps_simuladas import Telefono
from tests.test_abaco_write import SNAP

AHORA = datetime(2026, 12, 30, 12, 0)


def catalogo(*tools):
    return json.dumps({"tools": [{"name": "x", "description": "Hace x", "params": {"a": "un dato"}, **t} for t in tools]})


class Hub:
    """[catalogos]: app -> herramientas (reemplaza el catálogo de verdad). [ahora]: el reloj, para lo que envejece."""

    def __init__(self, catalogos=None, store=None, **otras):
        self.ahora, self.lee, self.dicho = AHORA, False, ""
        self.outbox, self.gate = Outbox(), ReplyGate(lambda c, t: None)
        self.tel = Telefono(self.outbox, **otras)
        for app, tools in (catalogos or {}).items():
            self.tel.apps[app].tools = {t["name"]: t for t in tools}
        self.enlaces = Enlaces(self.outbox, self.gate, wait=1.0, fuera=lambda: self.lee, oido=lambda: self.dicho, hechas=Hechas(store, lambda: self.ahora))
        self.t = {t.name: t.fn for t in phone_tools(self.outbox, self.gate, wait=1.0, now=lambda: AHORA, enlaces=self.enlaces) + self.enlaces.tools()}

    def usa(self, app, herramienta, **datos):
        return self.t["usar_app"](app=app, herramienta=herramienta, datos=datos)

    def deshaz(self, **a):
        return self.t["deshacer_en_app"](**a)

    def dice(self, r):
        k = self.gate.answer(r)
        if k != "sent":
            return k
        ok, d = self.outbox.wait(self.gate.last_run_id, 1.0)
        return say(self.gate.last_ok, d) if ok else say(self.gate.last_fail, d)


def h1(**t):
    return Hub({"filament": [{"name": "cosa", "description": "Hace la cosa", "effect": "write", "params": {"nombre": "cuál"}, **t}]})


# ---------------------------------------------------------------- qué se pregunta

@pytest.mark.parametrize("t,pregunta", [
    ({"kind": "create", "undo": True}, False), ({"kind": "change", "undo": True}, False), ({"kind": "CREATE", "undo": True}, False),
    ({"kind": "delete", "undo": True}, True), ({"kind": "create"}, True), ({"kind": "change", "undo": False}, True), ({"kind": "create", "undo": "si"}, True),
    ({"kind": "magia", "undo": True}, True), ({"kind": None, "undo": True}, True), ({"kind": 7, "undo": True}, True), ({"undo": True}, True), ({}, True),
])
def test_solo_lo_que_agrega_o_cambia_y_se_deshace_va_sin_preguntar(t, pregunta):
    h = h1(**t)
    out = h.usa("filament", "cosa", nombre="Ana")
    assert out.startswith("NO hecho todavía") is pregunta and len(h.tel.apps["filament"].hechas) == (0 if pregunta else 1)


@pytest.mark.parametrize("t", [{"effect": "read", "kind": "delete"}, {"kind": "delete"}, {"effect": "borra"}])
def test_un_catalogo_contradictorio_se_trata_como_que_escribe(t):
    assert parse_catalog(catalogo(t))[0].writes


def test_las_de_antes_siguen_igual_con_un_catalogo_viejo_y_con_uno_nuevo_manda_kind():
    vieja = {"name": "apuntar_idea", "description": "Apunta", "effect": "write", "params": {"titulo": "la idea"}}
    assert ("filament", "apuntar_idea") in DIRECTAS
    assert Hub({"filament": [vieja]}).usa("filament", "apuntar_idea", titulo="Llavero").startswith("HECHO")
    assert Hub({"filament": [{**vieja, "kind": "create"}]}).usa("filament", "apuntar_idea", titulo="Llavero").startswith("NO hecho")   # sin undo


def test_borrar_no_se_da_por_aprobado_con_un_si_de_antes():
    h = Hub()
    h.usa("filament", "cancelar_pedido", pedido="Juan")
    h.tel.apps["filament"].falla = "Hay dos de Juan: ¿el 12 o el 15?"
    assert "¿el 12 o el 15?" in h.dice("sí")
    h.gate.aprueba("¿Borro el pedido Juan 12 en Filament Studio?", "filament.cancelar_pedido")   # como lo deja el API
    assert h.usa("filament", "cancelar_pedido", pedido="12").startswith("NO hecho todavía") and h.tel.apps["filament"].hechas == []


def test_si_falta_un_dato_la_pregunta_de_la_app_llega_y_no_queda_nada_que_deshacer():
    h = Hub()
    h.tel.apps["abaco"].falla = "Hay varias cuentas: ¿Oro o Efectivo?"
    out = h.usa("abaco", "crear_suscripcion", nombre="Música", monto=129)
    assert "Ábaco no lo hizo: Hay varias cuentas: ¿Oro o Efectivo?" in out and "Pregúntaselo" in out
    assert "No tengo nada mío" in h.deshaz()


@pytest.mark.parametrize("dicho,clave", [("Ábaco", "abaco"), ("Filament Studio", "filament"), ("launcher", "inicio"), ("JeanLauncher", "inicio"), ("abaco", "abaco"), ("banco", "banco")])
def test_la_app_se_puede_nombrar_como_la_dice_la_gente(dicho, clave):
    assert clave_app(dicho) == clave


def test_los_datos_pueden_llegar_escritos_como_json():
    t = parse_catalog(catalogo({"effect": "read"}))[0]
    assert clean_args('{"a": 3}', t) == ({"a": 3}, "")


def test_la_misma_orden_dos_veces_en_un_turno_no_se_duplica_pero_en_otro_si():
    h = Hub()
    h.dicho = "anota 85 de tacos"
    assert h.t["anotar_en_abaco"](tipo="gasto", monto=85, descripcion="Tacos", cuenta="Efectivo").startswith("HECHO")
    out = h.usa("abaco", "registrar_gasto", monto="85", que="tacos")   # el modelo lo intenta también por el otro camino
    assert "No lo repetí" in out and len(h.tel.apps["abaco"].hechas) == 1
    assert h.usa("abaco", "registrar_gasto", monto="40", que="camión").startswith("HECHO")
    h.dicho = "otros 85 de tacos"
    assert h.usa("abaco", "registrar_gasto", monto=85, que="Tacos").startswith("HECHO") and len(h.tel.apps["abaco"].hechas) == 3


# ---------------------------------------------------------------- deshacer

def test_deshacer_manda_el_id_de_la_orden_y_se_recuerda_tras_reiniciar_el_hub(tmp_path):
    ruta = str(tmp_path / "a.db")
    h = Hub(store=Store(ruta))
    h.usa("abaco", "crear_meta", nombre="Viaje", monto=5000)
    orden = h.tel.apps["abaco"].hechas[0]
    nuevo = Hub(store=Store(ruta))   # otro proceso, la misma base
    nuevo.tel.apps = h.tel.apps
    assert nuevo.deshaz().startswith("HECHO") and orden["deshecha"]
    assert nuevo.tel.corridas()[-1]["args"] == {"orden": orden["id"]}


def test_deshacer_por_app_o_por_lo_que_era():
    h = Hub()
    h.usa("abaco", "crear_suscripcion", nombre="Música", monto=129)
    h.usa("abaco", "crear_meta", nombre="Viaje", monto=5000)
    h.usa("inicio", "cambiar_modo", modo="noche")
    assert "crear_suscripcion" in h.deshaz(que="la música") and h.tel.apps["abaco"].vivas() == ["crear_meta"]
    assert "crear_meta" in h.deshaz(app="Ábaco") and h.tel.apps["inicio"].vivas() == ["cambiar_modo"]
    assert "No tengo algo mío con «taller»" in h.deshaz(que="taller")


def test_lo_que_hizo_hace_rato_se_pregunta_antes_de_deshacerlo():
    h = Hub()
    h.usa("abaco", "crear_meta", nombre="Viaje", monto=5000)
    h.ahora += timedelta(hours=2)
    out = h.deshaz()
    assert "NO deshecho todavía" in out and "¿Deshago en Ábaco «Hice crear_meta Viaje 5000.»?" in out and h.tel.apps["abaco"].vivas() == ["crear_meta"]
    assert h.dice("sí, deshazlo").startswith("Deshecho") and h.tel.apps["abaco"].vivas() == []
    assert "No tengo nada mío" in h.deshaz()


def test_si_no_se_pudo_deshacer_la_de_antes_no_se_deshace_sola():
    h = Hub()
    h.usa("abaco", "crear_suscripcion", nombre="Música", monto=129)
    h.usa("abaco", "crear_meta", nombre="Viaje", monto=5000)
    h.tel.apps["abaco"].falla = "Eso cambió después en Ábaco, así que no lo toqué."
    out = h.deshaz()
    assert "no lo deshizo: Eso cambió después" in out and "crear_suscripcion" in out
    assert "NO deshecho todavía" in h.deshaz()   # «inténtalo otra vez» no debe llevarse la suscripción
    assert h.tel.apps["abaco"].vivas() == ["crear_suscripcion", "crear_meta"]


def test_si_la_app_estaba_dormida_la_orden_sigue_siendo_la_ultima():
    h = Hub()
    h.usa("abaco", "crear_meta", nombre="Viaje", monto=5000)
    h.tel.apps["abaco"].falla = "Ábaco no respondió."
    assert "no respondió" in h.deshaz() and h.deshaz().startswith("HECHO")


def test_una_orden_sin_acuse_tambien_se_puede_deshacer(monkeypatch):
    monkeypatch.setattr("aurora.app_links.ACT_WAIT", 1.0)
    h = Hub()
    h.usa("abaco", "ver_resumen")
    verdadero, h.outbox.report = h.outbox.report, lambda *a: False   # se hizo, pero el acuse se perdió
    out = h.usa("abaco", "crear_meta", nombre="Viaje", monto=5000)
    h.outbox.report = verdadero
    assert "no confirmó" in out and h.tel.apps["abaco"].vivas() == ["crear_meta"]
    assert h.deshaz().startswith("HECHO") and h.tel.apps["abaco"].vivas() == []


def test_usar_app_con_deshacer_aurora_es_lo_mismo_y_no_se_cree_el_id_del_modelo():
    h = Hub()
    h.usa("eureka", "crear_mapa", titulo="Huerto")
    assert h.usa("eureka", "deshacer_aurora", orden="inventada").startswith("HECHO") and h.tel.apps["eureka"].vivas() == []


def test_una_app_que_no_sabe_deshacer_lo_dice():
    h = Hub({"filament": [{"name": "apuntar_idea", "description": "Apunta", "effect": "write", "params": {"titulo": "la idea"}}]})
    h.usa("filament", "apuntar_idea", titulo="Llavero")
    assert "todavía no me deja deshacerlo" in h.deshaz()


def test_solo_se_guardan_las_ultimas_y_una_base_rara_no_rompe():
    l = Hechas(now=lambda: AHORA)
    for i in range(TOPE + 5):
        l.anota("abaco", str(i), f"cosa {i}")
    assert len(l.todas()) == TOPE and l.todas()[0].id == str(TOPE + 4)

    class Rara:
        setting = staticmethod(lambda k: '[{"app": 1}]')
        set_setting = staticmethod(lambda k, v: None)
    assert Hechas(Rara()).todas() == []


# ---------------------------------------------------------------- Ábaco: una sola puerta

@pytest.mark.parametrize("herramienta,datos,tool,args", [
    ("anotar_en_abaco", dict(tipo="gasto", monto=85, descripcion="Tacos", categoria="comida", cuenta="Oro"), "registrar_gasto",
     {"monto": 85.0, "que": "Tacos", "categoria": "comida", "cuenta": "Oro"}),
    ("anotar_en_abaco", dict(tipo="gasto", monto=85, categoria="comida", fecha="2026-12-29"), "registrar_gasto", {"monto": 85.0, "que": "Comida", "categoria": "comida", "fecha": "2026-12-29"}),
    ("anotar_en_abaco", dict(tipo="ingreso", monto=900, descripcion="Venta", categoria="freelance"), "registrar_ingreso", {"monto": 900.0, "que": "Venta", "tipo": "freelance"}),
    ("pagar_tarjeta_en_abaco", dict(tarjeta="Azul", monto=300), "pagar_tarjeta", {"tarjeta": "Azul", "monto": 300}),
    ("traspasar_en_abaco", dict(monto=200, de="Oro", a="Efectivo"), "traspasar", {"monto": 200, "desde": "Oro", "hacia": "Efectivo"}),
])
def test_con_abaco_v2_todo_entra_por_el_contrato_y_se_deshace_igual(herramienta, datos, tool, args):
    h = Hub(abaco=(True, json.dumps(SNAP)), abaco_add=(True, "Anotado en Ábaco."))
    assert h.t[herramienta](**datos).startswith("HECHO")
    assert [(c["tool"], c["args"]) for c in h.tel.corridas()] == [(tool, args)]
    assert not [c for c in h.tel.sent if c["type"] == "abaco_add"]
    assert h.deshaz().startswith("HECHO: Deshecho")


def test_los_montos_locos_se_paran_antes_de_llegar_a_abaco():
    h = Hub()
    for m in (0, -5, 50_000_000, "muchos"):
        assert "monto exacto" in h.t["anotar_en_abaco"](tipo="gasto", monto=m, descripcion="x")
    assert h.tel.corridas() == []


def viejo(**otras):
    """El Ábaco que aún no conoce el contrato: contesta por el puente de siempre."""
    h = Hub(abaco=(True, json.dumps(SNAP)), **{"abaco_add": (True, "Anotado en Ábaco."), "abaco_undo": (True, "Listo, lo quité de Ábaco."), **otras})
    del h.tel.apps["abaco"]
    return h


def test_con_un_abaco_de_antes_sigue_el_puente_con_su_pregunta_y_su_deshacer():
    h = viejo()
    out = h.t["anotar_en_abaco"](tipo="gasto", monto=50, descripcion="Tacos", categoria="comida", cuenta="Nómina")
    assert "¿Anoto gasto de $50.00 en Comida (Tacos) desde Nómina?" in out and h.dice("sí, anótalo") == "Anotado en Ábaco."
    assert "¿Quito de Ábaco el gasto de $50.00 (Tacos)?" in h.deshaz() and h.dice("sí, quítalo") == "Listo, lo quité de Ábaco."
    assert h.tel.sent[-1]["type"] == "abaco_undo" and "No tengo nada mío" in h.deshaz()
    assert "NO anotado" in h.t["anotar_en_abaco"](tipo="gasto", monto=50, categoria="comida", cuenta="Nómina", fecha="2026-12-01")


def test_lo_del_puente_se_deshace_por_su_id_si_abaco_ya_se_actualizo():
    h = viejo()
    h.t["anotar_en_abaco"](tipo="gasto", monto=50, descripcion="Tacos", categoria="comida", cuenta="Nómina")
    h.dice("sí")
    orden = next(c["id"] for c in h.tel.sent if c["type"] == "abaco_add")
    h.tel.apps["abaco"] = Hub().tel.apps["abaco"]
    h.tel.apps["abaco"].hechas.append({"id": orden, "tool": "add", "args": {}, "deshecha": False})
    assert h.deshaz().startswith("HECHO") and h.tel.corridas()[-1]["args"] == {"orden": orden}


def test_sin_telefono_no_se_espera_dos_veces():
    o = Outbox()
    en = Enlaces(o, ReplyGate(lambda c, t: None), wait=0.05)
    t = {t.name: t.fn for t in phone_tools(o, ReplyGate(lambda c, t: None), wait=0.05, enlaces=en) + en.tools()}
    pedidas = []
    orig, o.push = o.push, lambda c, d=None: pedidas.append(c["type"]) or orig(c, d)
    assert "no confirmó" in t["anotar_en_abaco"](tipo="gasto", monto=5, descripcion="x") and pedidas == ["app_tools"]
    pedidas.clear()
    t["apps_conectadas"]()
    assert pedidas == ["app_tools"]   # si no contesta por una app, no se pregunta por las otras tres


def test_con_apps_conectadas_hay_un_solo_deshacer():
    h = Hub()
    assert "deshacer_abaco" not in h.t and "deshacer_en_app" in h.t


def test_deshacer_una_idea_guardada_en_la_bandeja_la_borra_con_su_si():
    h = Hub(idea=(True, "ok"))
    h.t["guardar_idea"](texto="Vender llaveros")
    assert "Guardada" in h.dice("sí")
    assert "¿Mando «Vender llaveros» a la papelera" in h.deshaz()


# ---------------------------------------------------------------- buscar, bitácora y lo ajeno

def test_buscar_no_depende_de_acentos_ni_de_terminaciones():
    assert palabras("¡Bórralas, por favor!") == palabras("borrar") == ["borrar"]
    assert palabras("suscripciones") == palabras("SUSCRIPCIÓN") and palabras("quiero que me lo") == []
    assert busca([], "algo") == [] and busca(parse_catalog(catalogo({"name": "ver_x"})), "zanahoria") == []


def test_buscar_algo_que_no_hay_lo_dice():
    assert "No encontré nada con «zanahorias moradas»" in Hub().t["apps_conectadas"](app="inicio", buscar="zanahorias moradas")


def test_la_bitacora_cuenta_lo_que_dijo_la_app_y_no_lo_que_fallo(tmp_path):
    h = Hub()
    j = Journal(Store(str(tmp_path / "a.db")), now=lambda: AHORA)
    t = {t.name: t.fn for t in j.watch(h.enlaces.tools())}
    t["usar_app"](app="Ábaco", herramienta="crear_meta", datos={"nombre": "Viaje", "monto": 5000})
    t["usar_app"](app="abaco", herramienta="ver_resumen")
    h.tel.apps["abaco"].falla = "No se pudo."
    t["usar_app"](app="abaco", herramienta="crear_meta", datos={"nombre": "Otra", "monto": 1})
    t["deshacer_en_app"]()
    assert [x.split(" ", 2)[2] for x in j.recent()] == ["En Ábaco: Hice crear_meta Viaje 5000.", "Deshice en tus apps: Deshecho: crear_meta."]


def test_que_trajo_texto_ajeno_y_que_no():
    Hub().usa("filament", "ver_clientes")
    assert trae_texto("filament", "ver_clientes") and trae_texto("Filament Studio", "cobros_pendientes")
    assert not trae_texto("filament", "crear_cliente") and not trae_texto("filament", "no_existe") and not trae_texto("abaco", "deshacer_aurora")


def test_dos_pedidos_a_la_vez_no_corrompen_la_lista():
    l = Hechas(now=lambda: AHORA)
    hilos = [threading.Thread(target=lambda n=n: [l.anota("abaco", f"{n}-{i}", "x") for i in range(30)]) for n in range(4)]
    [t.start() for t in hilos]; [t.join() for t in hilos]
    assert len(l.todas()) == TOPE


def test_el_hub_arranca_con_todo_conectado(monkeypatch, tmp_path):
    """main.py de verdad: las herramientas del agente ya traen Ábaco, el deshacer único y los chats exactos."""
    import aurora.main as main
    hecho = {}

    class Espia(main.Agent):
        def __init__(self, client, tools, *a, **k):
            super().__init__(client, tools, *a, **k)
            hecho.update(agente=self, t={t.name: t for t in tools})

    class Buzon(Outbox):
        def __init__(self, *a, **k):
            super().__init__(*a, **k)
            hecho["tel"] = Telefono(self, chats=(True, json.dumps([{"chat": "Ana", "app": "wa", "app_name": "WhatsApp", "group": True}])))
    monkeypatch.setattr(main, "Agent", Espia)
    monkeypatch.setattr(main, "Outbox", Buzon)
    monkeypatch.setenv("AURORA_TOKEN", "contrasena-larga")
    monkeypatch.setenv("ANTHROPIC_API_KEY", "sk-test")
    monkeypatch.setenv("GOOGLE_TOKEN_FILE", str(tmp_path / "nope.json"))
    main.build_app(str(tmp_path / "a.db"))
    t, tel = hecho["t"], hecho["tel"]
    assert "deshacer_abaco" not in t and "deshacer_aurora" not in t
    assert t["anotar_en_abaco"].fn(tipo="gasto", monto=85, descripcion="Tacos").startswith("HECHO")
    assert t["usar_app"].fn(app="abaco", herramienta="crear_meta", datos={"nombre": "Viaje", "monto": 5000}).startswith("HECHO")
    assert t["deshacer_en_app"].fn().startswith("HECHO") and tel.apps["abaco"].vivas() == ["registrar_gasto"]
    assert "Para el grupo Ana, en WhatsApp: voy" in t["draft_reply"].fn(chat="ana", text="voy")
    assert "Crear" not in str(t["usar_app"].schema) and len(json.dumps([t[n].description for n in ("apps_conectadas", "usar_app", "deshacer_en_app")])) < 1700
