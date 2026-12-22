"""0.32 (fase 4 del plan): Aurora sin Claude (reglas y modelo local de llama.cpp) y los ajustes del teléfono con Shizuku."""
import json
from datetime import datetime
from types import SimpleNamespace as NS

import pytest

from aurora.agent import Agent
from aurora.calendar import FakeCalendar
from aurora.config import Config
from aurora.inbox import Inbox
from aurora.modelo_local import AVISO, LOCALES, ModeloLocal
from aurora.outbox import Outbox
from aurora.phone_tools import phone_tools
from aurora.reglas import Plan, Respaldo, a_voz, entender
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.store import Store
from aurora.tools import build_tools, memory_tools, task_tools

NOW = datetime(2026, 12, 21, 14, 0)


def mundo(tmp_path):
    store = Store(str(tmp_path / "a.db"), now=lambda: NOW)
    sched = Scheduler(store, lambda r, done: None, now=lambda: NOW)
    gate = ReplyGate(lambda c, t: None)
    tools = (build_tools(sched, Inbox(Config()), FakeCalendar(), gate, now=lambda: NOW)
             + task_tools(store, now=lambda: NOW, gate=gate) + memory_tools(store, gate))
    return store, sched, gate, tools


def compras(store):
    return [t["text"] for t in store.task_board(NOW)["todo"] if t.get("list") == "compras"]


# ---- las reglas: qué entienden

@pytest.mark.parametrize("dicho,cosas", [
    ("agrega leche a compras", ["leche"]),
    ("Agrégame leche, pan y 2 kg de tortilla a la lista de compras.", ["leche", "pan", "2 kg de tortilla"]),
    ("pon jamón en compras", ["jamón"]),
    ("añade café a las compras", ["café"]),
])
def test_agregar_a_compras(dicho, cosas):
    planes = entender(dicho)
    assert [p.herramienta for p in planes] == ["add_task"] * len(cosas)
    assert [p.datos["text"] for p in planes] == cosas
    assert all(p.datos["lista"] == "compras" for p in planes)


@pytest.mark.parametrize("dicho", ["¿qué tengo que comprar?", "que me falta comprar", "mi lista de compras", "qué hay en compras"])
def test_leer_compras(dicho):
    assert entender(dicho) == [Plan("list_tasks", {"lista": "compras"})]


def test_otras_reglas():
    assert entender("¿Qué pendientes tengo?") == [Plan("list_tasks", {})]
    assert entender("mis recordatorios") == [Plan("list_reminders", {})]
    assert entender("anota una nota: el código del portón es azul") == [Plan("add_note", {"text": "el código del portón es azul", "es_nota": True})]
    assert entender("apunta un pendiente: llevar el coche al servicio") == [Plan("add_task", {"text": "llevar el coche al servicio"})]


@pytest.mark.parametrize("dicho", ["mándale a mamá que ya llegué", "llama a Pedro", "borra la leche de compras",
                                   "recuérdame mañana a las 5 ir por las placas", "gasté 200 en tacos", "", "compras"])
def test_lo_que_no_es_regla_no_se_adivina(dicho):
    assert entender(dicho) is None


def test_a_voz():
    assert a_voz("Lo puse en tu lista de compras (#12): leche, en Lácteos y huevo.") == "Lo puse en tu lista de compras: leche, en Lácteos y huevo."
    assert a_voz("NO borrado todavía. Pregúntale al usuario exactamente: ¿Borro el pendiente «pan»?") == "¿Borro el pendiente «pan»?"
    assert "Dile" not in a_voz("Lo puse en tus pendientes (#3), sin fecha. Dile al usuario ese día tal cual.")
    assert a_voz("Lácteos y huevo: #1 leche; #2 queso") == "Lácteos y huevo: leche; queso"


# ---- el respaldo de punta a punta

def test_sin_claude_se_anota_en_compras(tmp_path):
    store, _, gate, tools = mundo(tmp_path)
    r = Respaldo(tools, gate)
    out = r.atender("agrega leche y pan a compras")
    assert sorted(compras(store)) == ["leche", "pan"]
    assert "leche" in out and "pan" in out and "#" not in out


def test_sin_claude_lo_parecido_se_pregunta(tmp_path):
    store, _, gate, tools = mundo(tmp_path)
    r = Respaldo(tools, gate)
    r.atender("agrega leche a compras")
    out = r.atender("agrega leche a compras")
    assert out.endswith("?") and gate.pending() is not None
    assert compras(store) == ["leche"]
    assert gate.answer("sí") == "sent"
    assert compras(store) == ["leche", "leche"]


def test_sin_regla_ni_modelo_local_no_hay_respuesta(tmp_path):
    _, _, gate, tools = mundo(tmp_path)
    assert Respaldo(tools, gate).atender("cuéntame un chiste") is None


# ---- el modelo local (llama.cpp con la API de OpenAI)

class Llama:
    """llama-server falso: devuelve las respuestas en orden y guarda lo que recibió."""

    def __init__(self, *respuestas):
        self.respuestas, self.pedidos = list(respuestas), []

    def __call__(self, url, cuerpo, espera):
        self.pedidos.append((url, json.loads(json.dumps(cuerpo))))
        r = self.respuestas.pop(0)
        if isinstance(r, Exception):
            raise r
        return r


def dice(texto):
    return {"choices": [{"message": {"role": "assistant", "content": texto}}]}


def usa(nombre, **datos):
    return {"choices": [{"message": {"role": "assistant", "content": None, "tool_calls": [
        {"id": "c1", "type": "function", "function": {"name": nombre, "arguments": json.dumps(datos)}}]}}]}


def test_el_modelo_local_usa_herramientas_de_la_agenda(tmp_path):
    store, sched, gate, tools = mundo(tmp_path)
    llama = Llama(usa("set_reminder", text="ir por las placas", due_iso="2026-12-22T17:00"), dice("Listo, mañana a las 5."))
    local = ModeloLocal("http://127.0.0.1:8081", post=llama)
    out = local.responder("recuérdame mañana a las 5 ir por las placas", tools)
    assert out == "Listo, mañana a las 5."
    assert sched.pending()[0].text == "ir por las placas"
    url, cuerpo = llama.pedidos[0]
    assert url == "http://127.0.0.1:8081/v1/chat/completions"
    assert {t["function"]["name"] for t in cuerpo["tools"]} <= set(LOCALES)
    assert cuerpo["messages"][-1] == {"role": "user", "content": "recuérdame mañana a las 5 ir por las placas"}
    assert llama.pedidos[1][1]["messages"][-1]["role"] == "tool"


def test_el_modelo_local_no_ve_lo_que_envia_o_cobra(tmp_path):
    _, _, gate, tools = mundo(tmp_path)
    outbox = Outbox()
    llama = Llama(usa("draft_reply", chat="Mamá", text="hola"), dice("No puedo."))
    out = ModeloLocal("http://x", post=llama).responder("dile a mamá hola", tools + phone_tools(outbox, gate))
    nombres = {t["function"]["name"] for t in llama.pedidos[0][1]["tools"]}
    assert "draft_reply" not in nombres and "call" not in nombres and "anotar_en_abaco" not in nombres
    assert gate.pending() is None and out == "No puedo."


def test_si_llama_no_responde_no_hay_respuesta(tmp_path):
    _, _, _, tools = mundo(tmp_path)
    assert ModeloLocal("http://x", post=Llama(OSError("apagado"))).responder("hola", tools) is None


def test_el_respaldo_usa_el_modelo_local_cuando_no_hay_regla(tmp_path):
    _, _, gate, tools = mundo(tmp_path)
    r = Respaldo(tools, gate, local=ModeloLocal("http://x", post=Llama(dice("Hola, Jean."))))
    assert r.atender("hola") == AVISO + "Hola, Jean."


# ---- el agente: cuándo entra el respaldo

class Caido:
    def __init__(self, error):
        self.error = error
        self.messages = NS(create=self._create)

    def _create(self, **kw):
        raise self.error


APIConnectionError = type("APIConnectionError", (Exception,), {})
BadRequestError = type("BadRequestError", (Exception,), {})


def test_si_claude_no_contesta_responde_el_respaldo(tmp_path):
    store, _, gate, tools = mundo(tmp_path)
    agent = Agent(Caido(APIConnectionError("sin red")), tools, Config(), respaldo=Respaldo(tools, gate))
    assert "leche" in agent.handle("agrega leche a compras")
    assert compras(store) == ["leche"]


def test_si_tampoco_hay_respaldo_dice_que_claude_falla(tmp_path):
    _, _, gate, tools = mundo(tmp_path)
    agent = Agent(Caido(APIConnectionError("sin red")), tools, Config(), respaldo=Respaldo(tools, gate))
    assert "problema al consultar a Claude" in agent.handle("cuéntame un chiste")


def test_un_pedido_mal_formado_no_cae_al_respaldo(tmp_path):
    store, _, gate, tools = mundo(tmp_path)
    agent = Agent(Caido(BadRequestError("malo")), tools, Config(), respaldo=Respaldo(tools, gate))
    assert "problema" in agent.handle("agrega leche a compras")
    assert compras(store) == []


def test_lo_de_la_pantalla_no_pasa_al_respaldo(tmp_path):
    store, _, gate, tools = mundo(tmp_path)
    agent = Agent(Caido(APIConnectionError("sin red")), tools, Config(), respaldo=Respaldo(tools, gate))
    agent.handle("agrega leche a compras", outside=True)
    assert compras(store) == []


# ---- ajustes del teléfono con Shizuku

def ajustes(outbox, gate, wait=0.2):
    return next(t for t in phone_tools(outbox, gate, wait=wait) if t.name == "ajuste_telefono").fn


def test_lo_que_no_corta_la_conexion_se_hace_sin_preguntar():
    outbox, gate = Outbox(), ReplyGate(lambda c, t: None)
    fn = ajustes(outbox, gate)
    vistas = []
    outbox.on_push = lambda cid: vistas.extend(c for c in list(outbox._q) if c[0]["id"] == cid)
    out = fn(ajuste="no_molestar", valor="on")
    orden = vistas[0][0]
    assert orden["type"] == "ajuste" and orden["ajuste"] == "no_molestar" and orden["valor"] == "on"
    assert gate.pending() is None and "no confirmó" in out


def test_lo_que_puede_dejar_sin_red_se_pregunta():
    for ajuste, valor in (("avion", "on"), ("wifi", "off"), ("datos", "off")):
        outbox, gate = Outbox(), ReplyGate(lambda c, t: None)
        out = ajustes(outbox, gate)(ajuste=ajuste, valor=valor)
        assert "NO hecho" in out and outbox.pop_all() == [] and gate.pending() is not None
        assert "conexión" in gate.reprompt()


@pytest.mark.parametrize("ajuste,valor", [("brillo", "150"), ("brillo", "mucho"), ("wifi", "quizá"), ("root", "on")])
def test_ajustes_que_no_existen(ajuste, valor):
    outbox, gate = Outbox(), ReplyGate(lambda c, t: None)
    out = ajustes(outbox, gate)(ajuste=ajuste, valor=valor)
    assert outbox.pop_all() == [] and gate.pending() is None and out


def test_sin_shizuku_dice_que_falta():
    outbox, gate = Outbox(), ReplyGate(lambda c, t: None)
    fn = ajustes(outbox, gate, wait=2)
    import threading

    def telefono():
        for _ in range(50):
            got = outbox.pop_all(wait=0.1)
            if got:
                outbox.report(got[0]["id"], False, "no_shizuku: Shizuku no está encendido")
                return
    threading.Thread(target=telefono).start()
    assert "Shizuku" in fn(ajuste="brillo", valor="40")
