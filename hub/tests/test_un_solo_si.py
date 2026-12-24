"""0.32.1: anotar en Filament Studio o en Ábaco pide un solo «sí» (Jean tuvo que decirlo cinco veces, 23 dic 2026)."""
import json
import threading

import pytest
from fastapi.testclient import TestClient

from aurora.agent import Agent
from aurora.api import create_app
from aurora.app_links import app_link_tools
from aurora.config import Config
from aurora.inbox import Inbox
from aurora.outbox import Outbox
from aurora.phone_tools import phone_tools
from aurora.reply_gate import ReplyGate
from tests.test_abaco_write import SNAP
from tests.test_agent import FakeClient, text, tool

TALLER = {"tools": [
    {"name": "registrar_gasto", "description": "Anota un gasto", "effect": "write", "params": {"concepto": "qué", "monto": "pesos"},
     "confirm": "¿Anoto un gasto de {monto} pesos en {concepto}?"},
    {"name": "cobros_pendientes", "description": "Quién debe", "effect": "read", "params": {}},
    {"name": "registrar_pago", "description": "Anota un pago", "effect": "write", "params": {"pedido": "número o cliente", "monto": "pesos"},
     "confirm": "¿Anoto un pago de {monto} pesos al pedido {pedido}?"},
    {"name": "avanzar_pedido", "description": "Pasa un pedido a su siguiente etapa", "effect": "write", "params": {"pedido": "número o cliente"},
     "confirm": "¿Paso el pedido {pedido} a su siguiente etapa?"},
    {"name": "nuevo_recordatorio", "description": "Anota un recordatorio del taller", "effect": "write", "params": {"titulo": "qué", "cuando": "día"},
     "confirm": "¿Anoto el recordatorio «{titulo}»?"},
    {"name": "apuntar_idea", "description": "Apunta una idea", "effect": "write", "params": {"titulo": "la idea", "nota": "detalle"},
     "confirm": "¿Apunto la idea «{titulo}»?"},
]}
PAGO = {"app": "filament", "herramienta": "registrar_pago", "datos": {"pedido": "Juan", "monto": 500}}


class Mundo:
    """El hub de verdad con un Claude y un teléfono de mentira. [taller] contesta cada app_run: (ok, detalle)."""

    def __init__(self, *replies, taller=None, abaco=(True, "Anotado en Ábaco. Te quedan $4,500.00 en Nómina.")):
        self.sent = []
        self.outbox = Outbox()
        contesta = list(taller or [(True, "Anoté 500 pesos al pedido de Juan.")])
        orig = self.outbox.push

        def push(cmd, on_delivered=None):
            cid = orig(cmd)
            self.sent.append(cmd)
            res = {"app_tools": lambda: (True, json.dumps(TALLER)), "abaco": lambda: (True, json.dumps(SNAP)), "abaco_add": lambda: abaco,
                   "app_run": lambda: contesta.pop(0) if len(contesta) > 1 else contesta[0]}.get(cmd["type"], lambda: (True, ""))()
            threading.Timer(0.01, lambda: self.outbox.report(cid, *res)).start()
            return cid
        self.outbox.push = push
        self.gate = ReplyGate(lambda c, t: None)
        self.claude = FakeClient(*replies)
        cfg, caja = Config(), {}
        fuera = lambda: caja["agent"].leyo_terceros()
        tools = app_link_tools(self.outbox, self.gate, wait=1, fuera=fuera, oido=lambda: caja["agent"].heard) \
            + phone_tools(self.outbox, self.gate, wait=1, oido=lambda: caja["agent"].heard)
        caja["agent"] = Agent(self.claude, tools, cfg)
        self.http = TestClient(create_app(caja["agent"], Inbox(cfg), self.gate, self.outbox, result_timeout=1))

    def dice(self, t):
        return self.http.post("/utterance", json={"text": t, "voice": True}).json()

    def anotado(self):
        return [c for c in self.sent if c["type"] in ("app_run", "abaco_add")]


# ---------------------------------------------------------------- entender el «sí»

SIES = ["sí", "si", "Sí.", "sí sí", "sí, anótalo", "sí anótalo por favor", "anótalo", "regístralo", "sí regístralo", "sí, apúntalo", "apúntalo",
        "sí ponlo", "ponlo", "sí agrégalo", "agrégalo", "márcalo", "sí márcalo", "pásalo", "confirmo", "sí confirmo", "confirmado", "ajá", "aja", "así",
        "así es", "está bien", "bueno", "listo", "perfecto", "de acuerdo", "sí, 500", "sí son 500 pesos", "que sí", "ya te dije que sí",
        "te dije que sí", "ya dije que sí", "sí Aurora", "sí a todo", "eso", "sí, el de Juan", "sí hazlo ya", "acepto", "yes", "okey", "sip", "sí guárdalo"]


@pytest.mark.parametrize("dicho", SIES)
def test_cualquier_si_normal_anota_en_filament_a_la_primera(dicho):
    m = Mundo(tool("usar_app", **PAGO), text("¿Anoto un pago de 500 pesos al pedido Juan en Filament Studio?"))
    assert m.dice("Juan me pagó 500")["awaiting"] is True
    r = m.dice(dicho)
    assert r["reply"] == "Anoté 500 pesos al pedido de Juan." and r["awaiting"] is False
    assert len(m.anotado()) == 1


@pytest.mark.parametrize("dicho", SIES)
def test_cualquier_si_normal_anota_en_abaco_a_la_primera(dicho):
    m = Mundo(tool("anotar_en_abaco", tipo="gasto", monto=500, descripcion="Tacos de Juan", categoria="comida", cuenta="Nómina"),
              text("¿Anoto gasto de $500.00 en Comida (Tacos de Juan) desde Nómina?"))
    m.dice("gasté 500 en tacos de nómina")
    assert m.dice(dicho)["reply"].startswith("Anotado en Ábaco") and len(m.anotado()) == 1


@pytest.mark.parametrize("dicho", ["no", "no, son 600", "sí pero son 600", "sí, 600", "mejor mañana", "cancela", "sí no", "espera", "¿sí?", "sí, mejor a Pedro",
                                   "no está bien", "eso no", "llámalo", "bórralo"])
def test_una_correccion_o_una_duda_nunca_anota(dicho):
    m = Mundo(tool("usar_app", **PAGO), text("¿Anoto un pago de 500 pesos al pedido Juan en Filament Studio?"), text("De acuerdo."))
    m.dice("Juan me pagó 500")
    m.dice(dicho)
    assert m.anotado() == []


@pytest.mark.parametrize("dicho", ["está bien", "bueno", "listo", "perfecto", "eso", "así", "sí, el de Juan", "sí, 500"])
def test_enviar_a_alguien_sigue_pidiendo_un_si_claro(dicho):
    enviados = []
    g = ReplyGate(lambda c, t: enviados.append(t))
    g.draft("Rosa", "Llego tarde")
    assert g.answer(dicho) != "sent" and enviados == []


@pytest.mark.parametrize("dicho", ["confirmo", "okey", "ya te dije que sí", "acepto"])
def test_un_si_claro_con_otras_palabras_tambien_envia(dicho):
    enviados = []
    g = ReplyGate(lambda c, t: enviados.append(t))
    g.draft("Rosa", "Llego tarde")
    assert g.answer(dicho) == "sent" and enviados == ["Llego tarde"]


# ---------------------------------------------------------------- no volver a preguntar lo ya aprobado

def test_si_claude_ya_pregunto_por_su_cuenta_no_se_pregunta_otra_vez():
    m = Mundo(text("¿Anoto los 500 pesos de Juan?"), tool("usar_app", **PAGO), text("Quedó anotado el pago de Juan."))
    m.dice("Juan me pagó 500")
    r = m.dice("sí")
    assert len(m.anotado()) == 1 and r["awaiting"] is False and "Quedó" in r["reply"]


def test_con_abaco_tampoco():
    m = Mundo(text("¿Anoto 500 pesos de tacos desde Nómina?"),
              tool("anotar_en_abaco", tipo="gasto", monto=500, descripcion="Tacos", categoria="comida", cuenta="Nómina"), text("Anotado."))
    m.dice("gasté 500 en tacos")
    m.dice("sí, anótalo")
    assert len(m.anotado()) == 1


def test_si_el_monto_no_es_el_que_aprobo_vuelve_a_preguntar():
    m = Mundo(text("¿Anoto los 500 pesos de Juan?"), tool("usar_app", app="filament", herramienta="registrar_pago", datos={"pedido": "Juan", "monto": 5000}),
              text("¿Anoto un pago de 5000 pesos al pedido Juan en Filament Studio?"))
    m.dice("Juan me pagó 500")
    assert m.dice("sí")["awaiting"] is True and m.anotado() == []


def test_si_el_pedido_no_es_el_que_aprobo_vuelve_a_preguntar():
    m = Mundo(text("¿Anoto los 500 pesos de Juan?"), tool("usar_app", app="filament", herramienta="registrar_pago", datos={"pedido": "Mariana", "monto": 500}),
              text("¿Anoto un pago de 500 pesos al pedido Mariana en Filament Studio?"))
    m.dice("Juan me pagó 500")
    assert m.dice("sí")["awaiting"] is True and m.anotado() == []


def test_un_si_a_otra_pregunta_no_aprueba_una_anotacion():
    m = Mundo(text("¿Quieres que te lea los pedidos de Juan de 500 pesos?"), tool("usar_app", **PAGO), text("¿Anoto un pago de 500 pesos al pedido Juan?"))
    m.dice("cómo va el taller")
    assert m.dice("sí")["awaiting"] is True and m.anotado() == []


def test_si_la_app_pidio_un_dato_el_si_sigue_valiendo():
    m = Mundo(tool("usar_app", **PAGO), text("¿Anoto un pago de 500 pesos al pedido Juan en Filament Studio?"),
              tool("usar_app", app="filament", herramienta="registrar_pago", datos={"pedido": "12", "monto": 500}), text("Quedó en el pedido 12."),
              taller=[(False, "Hay varios pedidos de Juan: #12 y #15. ¿Cuál?"), (True, "Anoté 500 pesos al pedido #12.")])
    m.dice("Juan me pagó 500")
    assert "Hay varios" in m.dice("sí")["reply"]
    r = m.dice("el 12")
    assert r["awaiting"] is False and [c["args"]["pedido"] for c in m.anotado()] == ["Juan", "12"]


def test_si_faltaba_la_cuenta_el_si_de_antes_sigue_valiendo():
    falta = tool("anotar_en_abaco", tipo="gasto", monto=500, descripcion="Tacos", categoria="comida")
    m = Mundo(text("¿Anoto los 500 pesos de tacos en Ábaco?"), falta, text("¿De qué cuenta, Nómina o Efectivo?"),
              tool("anotar_en_abaco", tipo="gasto", monto=500, descripcion="Tacos", categoria="comida", cuenta="Nómina"), text("Anotado."))
    m.dice("gasté 500 en tacos"); m.dice("sí")
    r = m.dice("de nómina")
    assert len(m.anotado()) == 1 and r["awaiting"] is False


def test_un_si_a_un_pago_no_marca_el_pedido_como_entregado():
    m = Mundo(text("¿Anoto los 500 pesos del pedido 12?"), tool("usar_app", app="filament", herramienta="avanzar_pedido", datos={"pedido": "12"}),
              text("¿Paso el pedido 12 a su siguiente etapa?"))
    m.dice("me pagaron 500 del 12")
    assert m.dice("sí")["awaiting"] is True and m.anotado() == []


@pytest.mark.parametrize("pregunta", ["¿Te pongo un recordatorio para cobrarle el pago de 500 a Juan?", "¿Le mando a Juan que ya me pagó los 500?",
                                      "¿Llamo a Juan por el pago de 500?", "¿Apunto la idea de cobrarle 500 a Juan?"])
def test_un_si_a_un_recordatorio_o_un_mensaje_no_anota_un_pago(pregunta):
    m = Mundo(text(pregunta), tool("usar_app", **PAGO), text("¿Anoto un pago de 500 pesos al pedido Juan?"))
    m.dice("lo de Juan")
    assert m.dice("sí")["awaiting"] is True and m.anotado() == []


def test_un_recordatorio_que_fallo_no_autoriza_un_pago():
    m = Mundo(tool("usar_app", app="filament", herramienta="nuevo_recordatorio", datos={"titulo": "Cobrar 500 a Juan", "cuando": "el 40"}),
              tool("usar_app", **PAGO), text("¿Anoto un pago de 500 pesos al pedido Juan?"), taller=[(False, "No entendí el día.")])
    assert m.dice("recuérdame cobrar 500 a Juan")["awaiting"] is True
    assert [c["tool"] for c in m.anotado()] == ["nuevo_recordatorio"]


def test_lo_aprobado_para_filament_no_vale_para_abaco():
    m = Mundo(tool("usar_app", app="filament", herramienta="registrar_gasto", datos={"concepto": "Nómina", "monto": 500}), text("¿Anoto un gasto de 500?"),
              tool("anotar_en_abaco", tipo="gasto", monto=500, descripcion="PLA", categoria="comida", cuenta="Nómina"), text("¿Lo anoto en Ábaco?"),
              taller=[(False, "No pude.")])
    m.dice("gasté 500 en nómina del taller"); m.dice("sí")
    assert m.dice("entonces en ábaco")["awaiting"] is True and [c["type"] for c in m.anotado()] == ["app_run"]


def test_si_tarda_en_contestar_y_la_pregunta_caduca_su_si_vale():
    m = Mundo(tool("usar_app", **PAGO), text("¿Anoto un pago de 500 pesos al pedido Juan en Filament Studio?"), tool("usar_app", **PAGO), text("Quedó."))
    m.dice("Juan me pagó 500")
    m.gate._at -= 1000   # se quedó sin contestar más de lo que dura la pregunta
    r = m.dice("sí, anótalo")
    assert len(m.anotado()) == 1 and r["awaiting"] is False


def test_si_el_telefono_no_confirmo_no_se_repite_solo():
    m = Mundo(tool("usar_app", **PAGO), text("¿Anoto un pago de 500 pesos al pedido Juan?"), tool("usar_app", **PAGO), text("¿Anoto un pago de 500 pesos al pedido Juan?"))
    m.dice("Juan me pagó 500")
    m.outbox.wait = lambda cid, t: None
    m.gate.last_wait = 0
    assert "no confirmó" in m.dice("sí")["reply"] and m.gate._aprobado is None


def test_el_si_se_gasta_una_sola_vez():
    m = Mundo(text("¿Anoto los 500 pesos de Juan?"), tool("usar_app", **PAGO), text("Quedó."), tool("usar_app", **PAGO),
              text("¿Anoto un pago de 500 pesos al pedido Juan en Filament Studio?"))
    m.dice("Juan me pagó 500"); m.dice("sí")
    assert m.dice("Juan pagó otros 500")["awaiting"] is True and len(m.anotado()) == 1


def test_un_no_borra_lo_aprobado():
    m = Mundo(tool("usar_app", **PAGO), text("¿Anoto un pago de 500 pesos al pedido Juan?"), text("De acuerdo."), tool("usar_app", **PAGO),
              text("¿Anoto un pago de 500 pesos al pedido Juan?"), taller=[(False, "No encontré ese pedido.")])
    m.dice("Juan me pagó 500"); m.dice("sí"); m.dice("no, olvídalo")
    assert m.dice("Juan me pagó 500")["awaiting"] is True and len(m.anotado()) == 1


def test_lo_aprobado_caduca():
    ahora = [0.0]
    g = ReplyGate(lambda c, t: None, clock=lambda: ahora[0])
    g.aprueba("¿Anoto los 500 pesos de Juan?")
    ahora[0] = 1000.0
    assert not g.ya_aprobo("abaco", [500, "Juan"], ("anot",))


# ---------------------------------------------------------------- lo que no mueve dinero no pregunta

@pytest.mark.parametrize("herramienta,datos", [("apuntar_idea", {"titulo": "Porta celular de pared"}), ("nuevo_recordatorio", {"titulo": "Comprar PLA", "cuando": "mañana"})])
def test_una_idea_o_un_recordatorio_del_taller_se_anotan_sin_preguntar(herramienta, datos):
    m = Mundo(tool("usar_app", app="filament", herramienta=herramienta, datos=datos), text("Anotado."), taller=[(True, "Lo anoté.")])
    r = m.dice("apunta eso en el taller")
    assert len(m.anotado()) == 1 and r["awaiting"] is False


def test_si_antes_leyo_algo_de_fuera_si_pregunta():
    m = Mundo(tool("usar_app", app="filament", herramienta="cobros_pendientes"),
              tool("usar_app", app="filament", herramienta="apuntar_idea", datos={"titulo": "Porta celular"}), text("¿Apunto la idea «Porta celular»?"),
              taller=[(True, "Juan debe 500.")])
    m.dice("quién me debe")
    assert [c["tool"] for c in m.anotado()] == ["cobros_pendientes"] and m.gate.pending() is not None


def test_mover_un_pedido_pide_un_solo_si():
    m = Mundo(tool("usar_app", app="filament", herramienta="avanzar_pedido", datos={"pedido": "Juan"}), text("¿Paso el pedido Juan a su siguiente etapa en Filament Studio?"),
              taller=[(True, "El pedido de Juan quedó en producción.")])
    m.dice("avanza el pedido de Juan")
    assert m.dice("sí, pásalo")["reply"] == "El pedido de Juan quedó en producción."


# ---------------------------------------------------------------- Ábaco pregunta menos

def test_si_falta_la_categoria_la_elige_claude_y_no_se_le_pregunta_a_jean():
    m = Mundo()
    out = {t.name: t for t in phone_tools(m.outbox, m.gate, wait=1)}["anotar_en_abaco"].fn(tipo="gasto", monto=50, cuenta="nomina", descripcion="Tacos")
    assert "Comida" in out and "no se la preguntes" in out and m.gate.pending() is None


def test_si_faltan_cuenta_y_categoria_solo_se_pregunta_la_cuenta():
    m = Mundo()
    out = {t.name: t for t in phone_tools(m.outbox, m.gate, wait=1)}["anotar_en_abaco"].fn(tipo="gasto", monto=50, descripcion="Tacos")
    assert "Falta la cuenta" in out and "Comida" in out and "no se la preguntes" in out
