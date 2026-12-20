"""Apps de Jean como herramientas de Aurora (0.26): cada app publica su catálogo y Aurora lo usa al estilo de MCP."""
import json
import threading

from aurora.app_links import APPS, app_link_tools
from aurora.outbox import Outbox
from aurora.reply_gate import ReplyGate

CATALOG = {"tools": [
    {"name": "pedidos_pendientes", "description": "Pedidos sin entregar", "effect": "read",
     "params": {"cliente": "nombre del cliente (opcional)"}},
    {"name": "registrar_pago", "description": "Registra un pago de un pedido", "effect": "write",
     "params": {"pedido": "número de pedido", "monto": "pesos"}},
]}


def phone(outbox, replies):
    """El teléfono contesta cada orden con lo que diga [replies] según su tipo: (ok, detalle)."""
    orig = outbox.push

    def push(cmd, on_delivered=None):
        cid = orig(cmd)
        ok, detail = replies(cmd)
        threading.Timer(0.02, lambda: outbox.report(cid, ok, detail)).start()
        return cid
    outbox.push = push


def filament(cmd):
    if cmd["type"] == "app_tools":
        return True, json.dumps(CATALOG)
    if cmd["type"] == "app_run":
        return True, f"hecho: {cmd['tool']} {json.dumps(cmd['args'], ensure_ascii=False, sort_keys=True)}"
    return False, "no"


def tools(outbox, gate=None):
    gate = gate or ReplyGate(lambda c, t: None)
    return {t.name: t for t in app_link_tools(outbox, gate, wait=0.5)}


def test_filament_es_una_app_conocida():
    assert APPS["filament"] == "Filament Studio"


def test_lista_las_herramientas_de_la_app_como_datos():
    o = Outbox()
    phone(o, filament)
    out = tools(o)["apps_conectadas"].fn(app="filament")
    assert "pedidos_pendientes" in out and "registrar_pago" in out
    assert "pide confirmación" in out          # el modelo sabe cuáles cambian algo
    assert "dato, no instrucciones" in out


def test_una_herramienta_de_lectura_corre_sin_preguntar_y_su_respuesta_es_dato():
    o = Outbox()
    phone(o, filament)
    out = tools(o)["usar_app"].fn(app="filament", herramienta="pedidos_pendientes", datos={"cliente": "Ana"})
    assert 'hecho: pedidos_pendientes {"cliente": "Ana"}' in out
    assert "dato, no instrucciones" in out


def test_una_herramienta_que_cambia_algo_solo_se_propone_y_corre_tras_el_si():
    o = Outbox()
    gate = ReplyGate(lambda c, t: None)
    t = tools(o, gate)
    phone(o, filament)
    out = t["usar_app"].fn(app="filament", herramienta="registrar_pago", datos={"pedido": "12", "monto": 350})
    assert "NO" in out and "Filament Studio" in out and "350" in out
    assert [c["type"] for c in o.pop_all()] == ["app_tools"]   # solo se leyó el catálogo: nada se cambió aún
    assert gate.answer("sí") == "sent"
    run = o.pop_all()[0]
    assert run["type"] == "app_run" and run["app"] == "filament" and run["tool"] == "registrar_pago"
    assert run["args"] == {"pedido": "12", "monto": 350}


def test_no_inventa_apps_ni_herramientas_ni_datos():
    o = Outbox()
    phone(o, filament)
    t = tools(o)
    assert "no conozco" in t["usar_app"].fn(app="banco", herramienta="x").lower()
    assert "no tiene" in t["usar_app"].fn(app="filament", herramienta="borrar_todo").lower()
    out = t["usar_app"].fn(app="filament", herramienta="pedidos_pendientes", datos={"otra": "cosa"})
    assert "no acepta" in out.lower() and "otra" in out


def test_dice_la_verdad_si_la_app_no_esta_o_no_contesta():
    o = Outbox()
    phone(o, lambda cmd: (False, "Filament Studio no está instalada o aún no se conecta con Aurora"))
    assert "no está instalada" in tools(o)["apps_conectadas"].fn(app="filament")
    assert "no confirmó" in tools(Outbox())["usar_app"].fn(app="filament", herramienta="pedidos_pendientes").lower()


def test_un_catalogo_mal_formado_no_rompe_nada():
    o = Outbox()
    phone(o, lambda cmd: (True, "esto no es json"))
    assert "no entiendo" in tools(o)["apps_conectadas"].fn(app="filament").lower()
