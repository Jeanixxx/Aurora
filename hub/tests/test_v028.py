"""0.28: lista de compras completa (cantidad, pasillo aprendido, tienda, comprados que se limpian sin borrarse, «lo de siempre»
y texto para compartir) y un hub que solo atiende tu red y Tailscale."""
from datetime import datetime, timedelta

from fastapi.testclient import TestClient

from aurora import compras
from aurora.agent import Agent
from aurora.api import create_app, trusted_client
from aurora.config import Config
from aurora.inbox import Inbox
from aurora.outbox import Outbox
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.screens import screen_for
from aurora.store import Store
from aurora.sync import Sync
from aurora.tools import task_tools
from tests.test_agent import FakeClient

NOW = datetime(2026, 12, 22, 11, 0)


def tool(tools, name):
    return next(t for t in tools if t.name == name).fn


def api(tmp_path, **kw):
    store, cfg = Store(str(tmp_path / "a.db")), Config()
    sched = Scheduler(store, lambda r, d: None)
    app = create_app(Agent(FakeClient(), [], cfg), Inbox(cfg), ReplyGate(lambda a, b: None), Outbox(), store=store, sched=sched, **kw)
    return store, TestClient(app)


# ---- cantidad y pasillo

def test_quantity_is_split_from_the_name():
    assert compras.separar("2 kg de tortilla") == ("tortilla", "2 kg")
    assert compras.separar("medio kilo de queso") == ("queso", "medio kilo")
    assert compras.separar("3 garrafones") == ("garrafones", "3")
    assert compras.separar("una docena de huevos") == ("huevos", "una docena")
    assert compras.separar("1/2 litro de crema") == ("crema", "1/2 litro")
    assert compras.separar("una escoba") == ("escoba", "")
    assert compras.separar("espuma para colchón") == ("espuma para colchón", "")
    assert compras.separar("las pilas AA") == ("pilas AA", "")


def test_aisle_is_guessed_by_known_words():
    assert compras.adivinar("Jitomates") == "Frutas y verduras"
    assert compras.adivinar("leche deslactosada") == "Lácteos y huevo"
    assert compras.adivinar("pasta de dientes") == "Higiene y farmacia"
    assert compras.adivinar("pasta para sopa") == "Despensa"
    assert compras.adivinar("garrafones") == "Bebidas"
    assert compras.adivinar("refacción del variador") == "Otros"


def test_a_corrected_aisle_is_learned_and_the_last_choice_wins(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    compras.aprender(store, "Croquetas", "Despensa", NOW)
    assert compras.pasillo(store, "croquetas") == "Despensa"
    compras.aprender(store, "croquetas", "Mascotas", NOW)
    assert compras.pasillo(store, "croquetas") == "Mascotas"
    compras.aprender(store, "croquetas", "Pasillo inventado", NOW)   # solo pasillos conocidos
    assert compras.pasillo(store, "croquetas") == "Mascotas"


# ---- por voz

def test_voice_adds_with_quantity_aisle_and_store(tmp_path):
    store = Store(str(tmp_path / "a.db"), now=lambda: NOW)
    tools = task_tools(store, now=lambda: NOW)
    out = tool(tools, "add_task")(text="2 kg de tortilla", lista="compras", tienda="Soriana")
    assert "tortilla (2 kg)" in out and "Panadería y tortillería" in out and "Soriana" in out
    t = store.open_shopping()[0]
    assert (t["text"], t["qty"], t["aisle"], t["tienda"]) == ("tortilla", "2 kg", "Panadería y tortillería", "Soriana")
    tool(tools, "add_task")(text="jitomate", lista="compras")
    listed = tool(tools, "list_tasks")(lista="compras")
    # en el orden de la tienda: frutas antes que tortillería
    assert listed.index("Frutas y verduras") < listed.index("Panadería y tortillería") and "2 kg de tortilla (Soriana)" in listed


def test_voice_changes_a_purchase_and_learns_the_aisle(tmp_path):
    store = Store(str(tmp_path / "a.db"), now=lambda: NOW)
    tools = task_tools(store, now=lambda: NOW)
    tool(tools, "add_task")(text="croquetas", lista="compras")
    tid = store.open_shopping()[0]["id"]
    out = tool(tools, "cambiar_compra")(id=tid, cantidad="2 bolsas", pasillo="Mascotas")
    assert "2 bolsas" in out and "Mascotas" in out
    assert compras.pasillo(store, "croquetas") == "Mascotas"
    assert "No hay una compra" in tool(tools, "cambiar_compra")(id=999, pasillo="Mascotas")


def test_cleared_purchases_leave_the_list_but_feed_the_usual_ones(tmp_path):
    clock = {"now": NOW - timedelta(days=20)}
    store = Store(str(tmp_path / "a.db"), now=lambda: clock["now"])
    tools = task_tools(store, now=lambda: clock["now"])
    for days in (20, 10):
        clock["now"] = NOW - timedelta(days=days)
        tool(tools, "add_task")(text="café", lista="compras")
        tool(tools, "add_task")(text="jabón", lista="compras")
        for t in store.open_shopping():
            store.complete_task(t["id"], clock["now"])
        assert "Quité 2" in tool(tools, "limpiar_comprados")()
    clock["now"] = NOW
    tool(tools, "add_task")(text="jabón", lista="compras")   # ya está en la lista: no se sugiere
    assert [t["text"] for t in store.task_board(NOW)["done"]] == []   # lo limpiado no vuelve a la pantalla
    found = compras.sugerencias(store, NOW)
    assert [s["text"] for s in found] == ["café"] and found[0]["times"] == 2
    assert "café" in tool(tools, "compras_sugerencias")()
    assert any("limpiado" in h["what"] for h in store.history_find("café"))   # sigue en el historial


def test_share_text_goes_by_aisle_and_can_be_for_one_store(tmp_path):
    items = [{"text": "tortilla", "qty": "2 kg", "aisle": "Panadería y tortillería", "tienda": "Soriana"},
             {"text": "garrafones", "qty": "3", "aisle": "Bebidas", "tienda": ""},
             {"text": "jitomate", "qty": "", "aisle": "Frutas y verduras", "tienda": "Soriana"}]
    full = compras.texto(items)
    assert full.splitlines()[0] == "Lista de compras" and "- 2 kg de tortilla" in full and "- 3 garrafones" in full
    assert full.index("Frutas y verduras") < full.index("Panadería")
    soriana = compras.texto(items, "Soriana")
    assert "garrafones" not in soriana and soriana.startswith("Lista de compras para Soriana")
    assert compras.texto([]) == ""


def test_purchases_open_the_shopping_window():
    assert screen_for([("add_task", {"text": "leche", "lista": "compras"})]) == "compras"
    assert screen_for([("list_tasks", {"lista": "compras"})]) == "compras"
    assert screen_for([("add_task", {"text": "llamar al técnico"})]) == "tasks"
    assert screen_for([("mostrar_ventana", {"ventana": "compras"})]) == "compras"


# ---- desde la pantalla y sin conexión

def test_screen_adds_and_changes_purchases(tmp_path):
    store, c = api(tmp_path)
    tid = c.post("/tasks", json={"text": "medio kilo de jamón", "list": "compras"}).json()["id"]
    t = store.task_item(tid)
    assert (t["text"], t["qty"], t["aisle"]) == ("jamón", "medio kilo", "Carnes y pescados")
    assert c.post(f"/tasks/{tid}/shop", json={"aisle": "Lácteos y huevo", "tienda": "La Comer"}).json() == {"ok": True}
    t = store.task_item(tid)
    assert (t["aisle"], t["tienda"], t["qty"]) == ("Lácteos y huevo", "La Comer", "medio kilo")
    assert c.post(f"/tasks/{tid}/shop", json={"tienda": ""}).json() == {"ok": True} and store.task_item(tid)["tienda"] == ""
    assert c.post(f"/tasks/{tid}/shop", json={"aisle": "Juguetería"}).status_code == 422
    assert c.post("/tasks/999/shop", json={"qty": "1"}).status_code == 404
    board = c.get("/board").json()["tasks"]["todo"][0]
    assert board["aisle"] == "Lácteos y huevo" and board["list"] == "compras"
    assert "jamón" in c.get("/compras/texto").json()["text"]
    store.complete_task(tid, datetime.now())
    assert c.post("/compras/limpiar").json() == {"cleared": 1}
    assert c.get("/compras/sugerencias").json()["items"] == []


def test_offline_purchases_get_quantity_and_aisle_when_they_sync(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    sync = Sync(store, Scheduler(store, lambda r, d: None))
    out = sync.apply([{"seq": 1, "op": "add", "kind": "task", "id": -5, "data": {"text": "2 litros de leche", "list": "compras"}},
                      {"seq": 2, "op": "shop", "kind": "task", "id": -5, "data": {"tienda": "Oxxo"}}], "tel", NOW)
    real = out["ids"][-5] if -5 in out["ids"] else out["ids"]["-5"]
    t = store.task_item(real)
    assert (t["text"], t["qty"], t["aisle"], t["tienda"]) == ("leche", "2 litros", "Lácteos y huevo", "Oxxo")


# ---- solo tu red y Tailscale

def test_only_home_and_tailscale_addresses_are_trusted():
    for host in ("127.0.0.1", "::1", "192.168.1.40", "10.0.0.8", "172.20.1.1", "100.64.0.1", "100.127.255.254",
                 "fd7a:115c:a1e0::1", "::ffff:192.168.1.40", "fe80::1%wlan0"):
        assert trusted_client(host), host
    for host in ("52.14.20.9", "8.8.8.8", "100.128.0.1", "2001:4860:4860::8888", "testclient", "", None):
        assert not trusted_client(host), host


def test_the_gate_answers_nothing_to_the_open_internet(tmp_path):
    store, cfg = Store(str(tmp_path / "a.db")), Config()
    app = create_app(Agent(FakeClient(), [], cfg), Inbox(cfg), ReplyGate(lambda a, b: None), Outbox(), token="clave-larga-aqui",
                     store=store, sched=Scheduler(store, lambda r, d: None), private_only=True)
    h = {"Authorization": "Bearer clave-larga-aqui"}
    outside = TestClient(app, client=("1.1.1.1", 4000))
    assert outside.get("/ping", headers=h).status_code == 403
    assert outside.post("/tasks", headers=h, json={"text": "x"}).status_code == 403
    assert not store.tasks()
    assert TestClient(app, client=("192.168.0.12", 4000)).get("/ping", headers=h).json() == {"ok": True}
