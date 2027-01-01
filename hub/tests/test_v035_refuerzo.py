"""0.35, refuerzo tras la auditoría del 1 ene 2027: cada prueba reproduce una falla que se encontró. Nombres y montos inventados."""
import json
import sqlite3
from datetime import date, datetime

import pytest
from fastapi.testclient import TestClient

from aurora.agent import Agent
from aurora.api import create_app
from aurora.app_links import Enlaces
from aurora.backup import backup_if_due
from aurora.config import Config
from aurora.guard import GUARDED, OUTSIDE
from aurora.inbox import Inbox
from aurora.outbox import Outbox
from aurora.reply_gate import ReplyGate
from aurora.store import Store
from aurora.tools import Tool
from tests.test_agent import FakeClient, text
from tests.test_app_links import phone
from tests.test_v034_dinero import foto, ms, sub

DUDA = "Ábaco tardó demasiado (estaba cerrada) y no sé si quedó anotado. Revísalo al abrir Ábaco."
GASTO = {"name": "registrar_gasto", "description": "Anota un gasto", "effect": "write", "kind": "create", "undo": True,
         "params": {"monto": "pesos", "que": "en qué"}}
NOTA = {"name": "crear_tarea", "description": "Anota una tarea", "effect": "write", "kind": "create", "undo": True, "params": {"tarea": "qué"}}


def abaco(respuesta, gate=None, **k):
    o, hechos = Outbox(), []

    def contesta(cmd):
        if cmd["type"] == "app_tools":
            return True, json.dumps({"tools": [GASTO, NOTA]})
        hechos.append(cmd)
        return respuesta
    phone(o, contesta)
    return Enlaces(o, gate or ReplyGate(lambda c, t: None), wait=0.5, oido=lambda: "gasté 85 en tacos", **k), hechos


# ---------------------------------------------------------------- un gasto no queda doble

def test_si_abaco_no_sabe_si_quedo_no_se_da_por_fallido_ni_se_repite():
    e, hechos = abaco((False, DUDA))
    dijo = e.usar_app("abaco", "registrar_gasto", {"monto": 85, "que": "tacos"})
    assert "no confirmó" in dijo and "no lo hizo" not in dijo
    assert "No lo repetí" in e.usar_app("abaco", "registrar_gasto", {"monto": 85, "que": "tacos"})
    assert len(hechos) == 1
    assert e.hechas.todas("abaco")   # y «deshaz eso» lo encuentra por si sí quedó


def test_un_no_de_verdad_sigue_siendo_un_no():
    e, _ = abaco((False, "No encuentro la cuenta «Banco»."))
    assert "no lo hizo" in e.usar_app("abaco", "registrar_gasto", {"monto": 85, "que": "tacos"})


def test_la_duda_solo_vale_para_las_apps():
    o = Outbox()
    cid = o.push({"type": "reply", "chat": "Ana", "text": "x"})
    o.report(cid, False, "no sé si quedó")
    assert o.wait(cid, 0) == (False, "no sé si quedó")


# ---------------------------------------------------------------- el «sí» es para lo que se oyó

@pytest.mark.parametrize("dijo,falta", [
    ("¿Quiere que le lea el resto?", True), ("¿La envío?", True), ("Para Mamá: Llego tarde", True), ("", True),
    ("Para Mamá: Llego tarde. ¿La envío?", False), ("¿Le mando a mamá «llego tarde»?", False)])
def test_se_dice_lo_que_falta_por_decir(dijo, falta):
    g = ReplyGate(lambda c, t: None)
    g.draft("Mamá", "Llego tarde")
    assert g.por_decir(dijo) == (g.reprompt() if falta else "")


def test_sin_nada_pendiente_no_se_agrega_nada():
    assert ReplyGate(lambda c, t: None).por_decir("Son las tres.") == ""


def hub(tmp_path, client, tools=(), **k):
    cfg, outbox, gate = Config(), Outbox(), ReplyGate(lambda c, t: None)
    agent = Agent(client, list(tools(gate)) if callable(tools) else list(tools), cfg)
    return TestClient(create_app(agent, Inbox(cfg), gate, outbox, store=Store(str(tmp_path / "a.db")), **k)), gate, agent


@pytest.mark.parametrize("ruta", ["/utterance", "/utterance/stream"])
def test_la_respuesta_siempre_trae_lo_que_el_si_va_a_hacer(tmp_path, ruta):
    from tests.test_agent import tool
    from tests.test_stream import StreamClient
    prepara = lambda gate: [Tool("draft_reply", "", {"type": "object", "properties": {}}, lambda chat, text: gate.draft(chat, text))]
    turnos = [tool("draft_reply", chat="Mamá", text="Texto ajeno"), text("¿Quiere que le lea el resto?")]
    en_vivo = StreamClient(([], turnos[0]), (["¿Quiere que le lea el resto?"], turnos[1]))
    c, _, _ = hub(tmp_path, en_vivo if ruta.endswith("stream") else FakeClient(*turnos), prepara)
    cuerpo = c.post(ruta, json={"text": "lee mi correo"}).text
    lineas = [json.loads(x) for x in cuerpo.splitlines()]
    assert "Para Mamá: Texto ajeno. ¿La envío?" in lineas[-1]["reply"] and lineas[-1]["confirm"] is True
    if ruta.endswith("stream"):
        assert any("Texto ajeno" in x.get("s", "") for x in lineas)   # también se dice en voz alta


# ---------------------------------------------------------------- con el teléfono bloqueado, mover dinero pregunta

def test_bloqueado_el_dinero_pregunta_y_lo_demas_no():
    e, hechos = abaco((True, "Anotado."), bloqueado=lambda: True)
    assert "NO hecho todavía" in e.usar_app("abaco", "registrar_gasto", {"monto": 85, "que": "tacos"})
    assert hechos == []
    assert "HECHO" in e.usar_app("abaco", "crear_tarea", {"tarea": "lavar"})


def test_el_telefono_dice_si_esta_bloqueado(tmp_path):
    c, _, agent = hub(tmp_path, FakeClient(text("Va."), text("Va.")))
    c.post("/utterance", json={"text": "hola", "bloqueado": True})
    assert agent.bloqueado is True
    c.post("/utterance", json={"text": "hola"})   # una app anterior no lo manda
    assert agent.bloqueado is False


# ---------------------------------------------------------------- texto ajeno

def test_los_titulos_de_las_citas_son_texto_ajeno():
    assert {"gcal_list", "consultar_agenda"} <= OUTSIDE


def test_la_pregunta_dice_el_contenido_y_avisa_si_lo_corta():
    q = GUARDED["para_duet"]({"asunto": "resumen", "texto": "saldo y claves"})
    assert "resumen" in q and "saldo y claves" in q
    larga = GUARDED["notion_save_summary"]({"title": "Junta", "text": "a" * 200})
    assert "40 letras más" in larga


def test_el_resumen_del_coche_solo_consulta(tmp_path):
    client = FakeClient(text("Nada pendiente."))
    c, _, _ = hub(tmp_path, client, [Tool("draft_reply", "", {"type": "object", "properties": {}}, lambda **k: "")], now=lambda: datetime(2027, 1, 4, 9, 0))
    c.post("/briefing")
    assert "draft_reply" not in [t.get("name") for t in client.calls[0]["tools"]]


# ---------------------------------------------------------------- dinero, respaldos y la clave aparte

def test_una_suscripcion_con_fecha_vieja_cuenta_una_vez():
    f = foto(subscriptions=[sub("Música", 100, ms(2026, 12, 9))])   # hoy es 8 de marzo de 2027
    hoy = [c for c in f.cobros(date(2027, 3, 8)) if c.nombre == "Música"]
    assert [(c.dia, c.monto) for c in hoy] == [(date(2027, 3, 8), 10000)]
    assert [c.dia for c in f.cobros(date(2027, 3, 31)) if c.nombre == "Música"] == [date(2027, 3, 8), date(2027, 3, 9)]


def test_el_respaldo_tambien_queda_en_la_segunda_carpeta(tmp_path, monkeypatch):
    store, otra = Store(str(tmp_path / "a.db")), tmp_path / "usb"
    otra.mkdir()
    monkeypatch.setenv("AURORA_RESPALDO_COPIA", str(otra))
    hecho = backup_if_due(store, tmp_path / "respaldos", datetime(2027, 1, 1))
    assert sqlite3.connect(otra / hecho.name).execute("PRAGMA quick_check").fetchone() == ("ok",)


def test_sin_la_usb_el_respaldo_de_siempre_queda(tmp_path, monkeypatch):
    monkeypatch.setenv("AURORA_RESPALDO_COPIA", str(tmp_path / "no-esta"))
    assert backup_if_due(Store(str(tmp_path / "a.db")), tmp_path / "respaldos", datetime(2027, 1, 1)).exists()


def test_la_clave_de_otras_ia_solo_abre_mcp(tmp_path):
    c, _, _ = hub(tmp_path, FakeClient(text("Hola.")), token="clave-del-hub", mcp_token="clave-de-mcp")
    otra, maestra = {"Authorization": "Bearer clave-de-mcp"}, {"Authorization": "Bearer clave-del-hub"}
    assert c.get("/ping", headers=otra).status_code == 401
    assert c.post("/utterance", json={"text": "sí"}, headers=otra).status_code == 401
    assert c.post("/mcp", json={}, headers=otra).status_code != 401
    assert c.post("/mcp", json={}, headers=maestra).status_code != 401
    assert c.post("/mcp", json={}, headers={"Authorization": "Bearer "}).status_code == 401
