"""0.34: que todo encaje. Las cuatro apps de Jean con sus catálogos de verdad (tests/catalogos; cada archivo dice de qué commit salió) contra
el hub: las entiende enteras, hace de una vez lo que se deshace, pregunta antes de borrar, deshace, y encuentra lo que se le pide."""
import pytest
from fastapi.testclient import TestClient

from aurora.agent import RESULT_KEEP, Agent
from aurora.api import create_app
from aurora.app_links import APPS, DATA, DETALLE_MAX, DIRECTAS, INDICE_MAX, INDICES_MAX, MAX_VALUE, Enlaces, parse_catalog
from aurora.config import Config
from aurora.inbox import Inbox
from aurora.outbox import Outbox
from aurora.phone_tools import phone_tools
from aurora.reply_gate import ReplyGate
from tests.apps_simuladas import APPS_REALES, CATALOGOS, Telefono, catalogo, ejemplo
from tests.test_agent import FakeClient, text, tool

TODAS = [(a, t) for a in APPS_REALES for t in catalogo(a)["tools"]]
ESCRIBEN = [(a, t) for a, t in TODAS if t["effect"] == "write" and t["name"] != "deshacer_aurora"]
nombre = lambda x: x if isinstance(x, str) else x["name"]


class Hub:
    """El hub con el teléfono simulado. [fuera]: ya se leyó texto de terceros en este turno."""

    def __init__(self, **otras):
        self.outbox = Outbox()
        self.tel = Telefono(self.outbox, **otras)
        self.gate, self.lee = ReplyGate(lambda c, t: None), False
        self.enlaces = Enlaces(self.outbox, self.gate, wait=1.0, fuera=lambda: self.lee)
        self.t = {t.name: t.fn for t in self.enlaces.tools()}

    def usa(self, app, herramienta, datos=None):
        return self.t["usar_app"](app=app, herramienta=herramienta, datos=datos or {})

    def dice(self, r):
        """Contesta la pregunta pendiente y, si era un sí, espera el acuse como el API."""
        k = self.gate.answer(r)
        if k != "sent":
            return k
        ok, d = self.outbox.wait(self.gate.last_run_id, 1.0)
        return self.gate.last_ok(d) if ok else self.gate.last_fail(d)


# ---------------------------------------------------------------- el contrato, app por app

def test_estan_las_cuatro_y_cada_catalogo_dice_de_donde_salio():
    assert set(APPS) == set(APPS_REALES) == {p.stem for p in CATALOGOS.glob("*.json")}
    assert all("Jeanixxx/" in catalogo(a)["_origen"] for a in APPS_REALES)


@pytest.mark.parametrize("app", APPS_REALES)
def test_el_hub_entiende_todas_las_herramientas(app):
    cat = catalogo(app)
    tools = parse_catalog(__import__("json").dumps(cat))
    assert [t.name for t in tools] == [t["name"] for t in cat["tools"]] and len({t.name for t in tools}) == len(tools)
    for t, c in zip(tools, cat["tools"]):
        assert t.writes == (c["effect"] == "write") and t.params == c["params"] and t.description
        assert t.kind == c.get("kind", "") and t.undo == c.get("undo", False)


@pytest.mark.parametrize("app", APPS_REALES)
def test_el_catalogo_cumple_el_contrato_v2(app):
    tools = catalogo(app)["tools"]
    for t in tools:
        assert t["effect"] in ("read", "write")
        assert ("kind" in t) == (t["effect"] == "write"), t["name"]
        assert t.get("kind") in (None, "create", "change", "delete"), t["name"]
        assert t["effect"] == "read" or t.get("undo") is True, f"{t['name']} no se deshace: el hub la preguntaría"
        if t.get("kind") == "delete":
            assert t["confirm"].startswith("¿") and t["confirm"].endswith("?")
        assert "\n" not in t["description"] and len(t["description"]) <= 200 and len(t.get("confirm", "")) <= 200
    des = next(t for t in tools if t["name"] == "deshacer_aurora")
    assert des["kind"] == "change" and list(des["params"]) == ["orden"] and des["params"]["orden"].startswith("(opcional)")


def test_lo_que_la_v1_hacia_sin_preguntar_sigue_existiendo():
    hay = {(a, t["name"]) for a, t in TODAS}
    assert DIRECTAS <= hay


# ---------------------------------------------------------------- hacer, preguntar y deshacer: todas

@pytest.fixture(scope="module")
def hub():
    return Hub()


@pytest.mark.parametrize("app,t", [x for x in ESCRIBEN if x[1]["kind"] != "delete"], ids=nombre)
def test_agregar_y_cambiar_se_hace_de_una_vez_y_se_deshace(hub, app, t):
    a = hub.tel.apps[app]
    out = hub.usa(app, t["name"], ejemplo(t))
    assert out.startswith("HECHO: Hice " + t["name"]) and "puedes deshacer" in out and hub.gate.pending() is None
    orden = a.hechas[-1]
    assert orden["tool"] == t["name"] and not orden["deshecha"]
    out = hub.t["deshacer_en_app"]()
    assert out.startswith(f"HECHO: Deshecho: {t['name']}.") and orden["deshecha"]
    assert hub.tel.sent[-1]["tool"] == "deshacer_aurora" and hub.tel.sent[-1]["args"] == {"orden": orden["id"]}


@pytest.mark.parametrize("app,t", [x for x in ESCRIBEN if x[1]["kind"] == "delete"], ids=nombre)
def test_borrar_siempre_pregunta_y_tambien_se_deshace(hub, app, t):
    a = hub.tel.apps[app]
    antes = len(a.hechas)
    out = hub.usa(app, t["name"], ejemplo(t))
    assert out.startswith("NO hecho todavía") and f"en {APPS[app]}" in out and len(a.hechas) == antes
    assert "{" not in out and all(str(v) in out for v in ejemplo(t).values())   # la pregunta dice exactamente qué se borra
    assert hub.dice("sí, bórralo").startswith("Hice " + t["name"]) and len(a.hechas) == antes + 1
    assert hub.t["deshacer_en_app"]().startswith("HECHO: Deshecho: " + t["name"]) and a.hechas[-1]["deshecha"]


@pytest.mark.parametrize("app,t", ESCRIBEN, ids=nombre)
def test_con_texto_ajeno_leido_todo_pregunta(app, t):
    h = Hub()
    h.lee = True
    assert h.usa(app, t["name"], ejemplo(t)).startswith("NO hecho todavía")
    assert h.tel.corridas() == [] and h.dice("no") == "cancelled" and h.tel.corridas() == []


@pytest.mark.parametrize("app,t", [x for x in TODAS if x[1]["effect"] == "read"], ids=nombre)
def test_consultar_no_pregunta_y_llega_como_dato(hub, app, t):
    out = hub.usa(app, t["name"], ejemplo(t))
    assert out.startswith(DATA.format(app=APPS[app])) and hub.gate.pending() is None


def test_hacia_atras_en_varias_apps_deshace_cada_cosa_en_la_suya():
    h = Hub()
    h.usa("abaco", "crear_suscripcion", {"nombre": "Música", "monto": 129})
    h.usa("inicio", "cambiar_modo", {"modo": "noche"})
    h.usa("filament", "crear_cliente", {"nombre": "Ana"})
    assert [h.t["deshacer_en_app"]().split(".")[0] for _ in range(3)] == [
        "HECHO: Deshecho: crear_cliente", "HECHO: Deshecho: cambiar_modo", "HECHO: Deshecho: crear_suscripcion"]
    assert all(not a.vivas() for a in h.tel.apps.values())
    assert "No tengo nada mío" in h.t["deshacer_en_app"]()


# ---------------------------------------------------------------- que quepan y se encuentren

@pytest.mark.parametrize("app", APPS_REALES)
def test_el_indice_de_cada_app_cabe_y_nombra_todo(hub, app):
    out = hub.t["apps_conectadas"](app=app)
    assert len(out) <= INDICE_MAX + 100
    assert all(t["name"] in out for t in catalogo(app)["tools"])


def test_el_indice_de_todas_juntas_cabe_y_dice_como_buscar(hub):
    out = hub.t["apps_conectadas"]()
    assert len(out) <= INDICES_MAX + 400 and all(n in out for n in APPS.values()) and "buscar" in out


@pytest.mark.parametrize("app,t", TODAS, ids=nombre)
def test_buscar_por_su_nombre_encuentra_cualquiera_y_cabe(hub, app, t):
    out = hub.t["apps_conectadas"](app=app, buscar=t["name"].replace("_", " "))
    assert f"- {t['name']}:" in out and len(out) <= DETALLE_MAX + 200
    for k, v in t["params"].items():
        if not v.startswith("(opcional)") and out.split("- ")[1].startswith(t["name"] + ":"):
            assert k in out   # los datos obligatorios de la primera siempre salen


FRASES = [
    ("abaco", "agrega una suscripción", "crear_suscripcion"), ("abaco", "crea una meta", "crear_meta"), ("abaco", "quita la suscripción de música", "quitar_suscripcion"),
    ("abaco", "cambia el colchón", "configurar_finanzas"), ("abaco", "agrega un préstamo", "crear_deuda"), ("abaco", "crea una cuenta de efectivo", "crear_cuenta"),
    ("abaco", "le presté 200 a alguien", "prestar_dinero"), ("abaco", "¿me alcanza para unos tenis?", "simular_compra"), ("abaco", "pausa la suscripción", "pausar_suscripcion"),
    ("abaco", "cambia mis días de pago", "configurar_finanzas"), ("abaco", "crea un presupuesto de comida", "crear_sobre"), ("abaco", "cuánto debo", "ver_deudas"),
    ("filament", "borra el pedido", "cancelar_pedido"), ("filament", "cambia el precio del pedido", "cambiar_pedido"), ("filament", "agrega un cliente", "crear_cliente"),
    ("filament", "anota un pago", "registrar_pago"), ("filament", "borra el cliente", "borrar"), ("filament", "crea un pedido", "crear_pedido"),
    ("inicio", "cambia el modo del launcher", "cambiar_modo"), ("inicio", "haz la letra más grande", "cambiar_tamano_de_letra"), ("inicio", "esconde una app", "ocultar_app"),
    ("inicio", "ponlo en modo oscuro", "cambiar_modo"), ("eureka", "mueve esta idea", "mover_idea"), ("eureka", "BORRA EL MAPA", "borrar_mapa"),
    ("eureka", "une estas dos ideas", "proponer_enlace"), ("eureka", "muévela a otra rama", "mover_idea"), ("eureka", "acomoda la bandeja", "acomodar_bandeja"),
]


@pytest.mark.parametrize("app,frase,herramienta", FRASES)
def test_lo_que_diria_jean_encuentra_la_herramienta(hub, app, frase, herramienta):
    assert f"- {herramienta}:" in hub.t["apps_conectadas"](app=app, buscar=frase)


@pytest.mark.parametrize("frase,app,herramienta", [("agrega una suscripción", "abaco", "crear_suscripcion"), ("crea una meta", "abaco", "crear_meta"),
                                                   ("borra el pedido", "filament", "cancelar_pedido"), ("cambia el modo del launcher", "inicio", "cambiar_modo"),
                                                   ("mueve esta idea", "eureka", "mover_idea")])
def test_sin_decir_la_app_tambien_y_sale_primero_con_su_app(hub, frase, app, herramienta):
    out = hub.t["apps_conectadas"](buscar=frase)
    assert f"(app «{app}»)" in out.split("- ")[0] and f"- {herramienta}:" in out and len(out) <= 2 * DETALLE_MAX + 100


@pytest.mark.parametrize("app,mala,buena", [("abaco", "agregar_suscripcion", "crear_suscripcion"), ("abaco", "nueva_meta", "crear_meta"), ("filament", "borrar_pedido", "cancelar_pedido"),
                                            ("eureka", "agregar_ideas", "proponer_ideas"), ("inicio", "modo_noche", "cambiar_modo")])
def test_un_nombre_inventado_sugiere_el_bueno_y_no_hace_nada(hub, app, mala, buena):
    n = len(hub.tel.corridas())
    out = hub.usa(app, mala, {})
    assert "no tiene" in out and buena in out and len(out) <= 1900 and len(hub.tel.corridas()) == n


# ---------------------------------------------------------------- con el agente y el API de verdad

class Mundo:
    def __init__(self, *replies, **otras):
        self.outbox = Outbox()
        self.tel = Telefono(self.outbox, **otras)
        self.gate = ReplyGate(lambda c, t: None)
        caja, cfg = {}, Config()
        oido = lambda: caja["a"].heard
        en = Enlaces(self.outbox, self.gate, wait=1.0, fuera=lambda: caja["a"].leyo_terceros(), oido=oido)
        self.claude = FakeClient(*replies)
        self.agent = caja["a"] = Agent(self.claude, phone_tools(self.outbox, self.gate, wait=1.0, oido=oido, enlaces=en) + en.tools(), cfg)
        self.http = TestClient(create_app(self.agent, Inbox(cfg), self.gate, self.outbox, result_timeout=1.0))

    def dice(self, t):
        return self.http.post("/utterance", json={"text": t, "voice": True}).json()


def test_una_platica_completa_agrega_busca_borra_y_deshace():
    usa = lambda app, h, **d: tool("usar_app", app=app, herramienta=h, datos=d)
    m = Mundo(tool("apps_conectadas", app="abaco", buscar="agrega suscripción"), usa("abaco", "crear_suscripcion", nombre="Música", monto=129), text("Agregué Música."),
              usa("filament", "cancelar_pedido", pedido="12"), text("¿Borro el pedido 12?"), tool("deshacer_en_app"), text("Listo, lo deshice."))
    assert m.dice("agrega la suscripción de música, 129 al mes")["awaiting"] is False
    assert m.tel.apps["abaco"].vivas() == ["crear_suscripcion"]
    assert m.dice("borra el pedido 12")["awaiting"] is True and m.tel.apps["filament"].hechas == []
    assert m.dice("sí")["reply"].startswith("Hice cancelar_pedido 12")
    m.dice("no, deshaz eso")
    assert m.tel.apps["filament"].vivas() == [] and m.tel.apps["abaco"].vivas() == ["crear_suscripcion"]


def test_dos_cosas_en_un_turno_se_hacen_las_dos_sin_preguntar():
    m = Mundo(tool("usar_app", app="abaco", herramienta="crear_suscripcion", datos={"nombre": "Música", "monto": 129}),
              tool("usar_app", app="eureka", herramienta="crear_mapa", datos={"titulo": "Huerto"}), text("Listo las dos."))
    assert m.dice("agrega música y crea el mapa huerto")["awaiting"] is False
    assert m.tel.apps["abaco"].vivas() == ["crear_suscripcion"] and m.tel.apps["eureka"].vivas() == ["crear_mapa"]


def test_si_en_el_turno_leyo_lo_de_una_app_escribir_ya_pregunta():
    m = Mundo(tool("usar_app", app="filament", herramienta="cobros_pendientes"),
              tool("usar_app", app="abaco", herramienta="crear_meta", datos={"nombre": "Viaje", "monto": 5000}), text("¿Creo la meta?"))
    assert m.dice("quién me debe")["awaiting"] is True and m.tel.apps["abaco"].hechas == []


def test_un_nombre_mal_dicho_no_cuenta_como_texto_ajeno():
    m = Mundo(tool("usar_app", app="abaco", herramienta="agregar_meta", datos={"nombre": "Viaje", "monto": 5000}),
              tool("usar_app", app="abaco", herramienta="crear_meta", datos={"nombre": "Viaje", "monto": 5000}), text("Listo."))
    assert m.dice("crea la meta del viaje")["awaiting"] is False and m.tel.apps["abaco"].vivas() == ["crear_meta"]


def test_un_indice_largo_se_recuerda_recortado_sin_romper_la_platica():
    m = Mundo(tool("apps_conectadas", app="abaco"), text("Puedo con muchas cosas."), text("Claro."))
    m.dice("qué puedes hacer en ábaco")
    m.dice("gracias")
    guardado = [b["content"] for msg in m.claude.calls[-1]["messages"] if isinstance(msg["content"], list) for b in msg["content"] if b.get("type") == "tool_result"]
    assert len(guardado) == 1 and len(guardado[0]) == RESULT_KEEP and "buscar=" in guardado[0]   # lo recortado dice que son solo nombres y cómo buscar


def test_un_dato_mas_largo_que_el_contrato_no_se_corta_a_escondidas():
    h = Hub()
    out = h.usa("eureka", "proponer_ideas", {"mapa": "Tienda", "ideas": "x" * (MAX_VALUE + 1)})
    assert "No hice nada" in out and "varias partes" in out and h.tel.corridas() == []
