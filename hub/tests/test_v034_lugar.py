"""0.34: cada cosa en su lugar. La tabla son frases inventadas, dichas como se dicen en México."""
import pytest

from aurora.agent import Agent
from aurora.config import Config
from aurora.lugar import (CITA, COMPRA, GASTO, IDEA, INGRESO, LUGARES, NOTA, PENDIENTE, RECORDATORIO, RECUERDO, en_su_lugar, lugar, lugar_de)
from aurora.phone_tools import phone_tools
from aurora.reply_gate import ReplyGate
from aurora.store import Store
from aurora.tools import Tool, memory_tools, task_tools
from tests.test_agent import FakeClient, text, tool

CLAROS = [
    ("recuérdame mañana a las 8 llevar los papeles", RECORDATORIO),
    ("oye Aurora, recuérdame en 20 minutos sacar la ropa", RECORDATORIO),
    ("avísame el viernes que vence la tenencia", RECORDATORIO),
    ("ponme una alarma a las 6 am", RECORDATORIO),
    ("tengo que recoger a los niños a las 2", RECORDATORIO),
    ("hay que apagar la bomba a las 10:30", RECORDATORIO),
    ("tengo que lavar el tinaco", PENDIENTE),
    ("hay que llevar la moto a servicio el sábado", PENDIENTE),
    ("no se me olvide pagar el agua", PENDIENTE),
    ("me falta mandar la factura del mes", PENDIENTE),
    ("agrega a mis pendientes arreglar la chapa", PENDIENTE),
    ("cambiar el foco del patio", PENDIENTE),
    ("necesito cotizar unas llantas", PENDIENTE),
    ("mañana tengo que llevar el coche al taller", PENDIENTE),
    ("el viernes hay que pagar la renta", PENDIENTE),
    ("mañana a las 8 hay que entregar las llaves", RECORDATORIO),
    ("mañana hay que comprar garrafones", COMPRA),
    ("mañana a las 5 tengo junta con el contador", CITA),
    ("el jueves tengo cita con el dentista a las 11", CITA),
    ("quedé de comer con Beto el sábado a las 3", CITA),
    ("agéndame una reunión con el proveedor el lunes a las 9", CITA),
    ("nos vemos con Lupe en la plaza a las 7", CITA),
    ("se me acabó el shampoo", COMPRA),
    ("ya no hay leche", COMPRA),
    ("hay que comprar croquetas", COMPRA),
    ("comprar dos kilos de tortillas", COMPRA),
    ("faltan huevos", COMPRA),
    ("pon jabón en la lista del súper", COMPRA),
    ("anota comprar pilas", COMPRA),
    ("apunta leche y huevos", COMPRA),
    ("que no se me olvide felicitar a Rosa", PENDIENTE),
    ("anota que tengo que ir al banco mañana", PENDIENTE),
    ("acabo de pagar 350 del internet", GASTO),
    ("ya cobré 4000 pesos", INGRESO),
    ("gasté 250 en gasolina", GASTO),
    ("me gasté como 180 pesos en tacos", GASTO),
    ("pagué quinientos de la luz", GASTO),
    ("compré unos tenis en 1,200 pesos", GASTO),
    ("me cobraron 90 por el estacionamiento", GASTO),
    ("anota que gasté 60 pesos en el camión", GASTO),
    ("me pagaron 3000 pesos del trabajo de ayer", INGRESO),
    ("me depositaron mil quinientos", INGRESO),
    ("vendí la bici en 2500 pesos", INGRESO),
    ("se me ocurrió hacer llaveros con el nombre de cada cliente", IDEA),
    ("tengo una idea para el logo: un colibrí", IDEA),
    ("guarda esta idea, un soporte plegable para el celular", IDEA),
    ("mi perro se llama Canelo", RECUERDO),
    ("no me gusta el cilantro", RECUERDO),
    ("prefiero que las juntas sean en la tarde", RECUERDO),
    ("recuerda que mi hermana cumple el 5 de mayo", RECUERDO),
]
# lo que nombró la persona se respeta, aunque hable de comprar, pagar o de una hora
RESPETA = [
    ("anota una nota: comprar terreno no conviene este año", NOTA),
    ("toma nota, la junta fue a las 10 y no llegó nadie", NOTA),
    ("guárdalo en mis notas: pagué 500 de más", NOTA),
    ("anota que el filtro mide 20 por 30", NOTA),
    ("apunta que la máquina 2 quedó con el rodillo nuevo", NOTA),
    ("nota: el proveedor cierra a las 6", NOTA),
]
NO_SE = [
    "hoy estuvo pesado el día", "¿a qué hora es la junta?", "tengo que contarte algo", "sí, anótalo", "me gusta esa canción", "gasté mucho este mes",
    "llama a mi mamá a las 5", "compré 2 kilos de tortilla", "tengo que pagar 500 pesos de la luz mañana" + " a ver si alcanza, tú qué dices?", "no tengo idea",
    "el dentista me cae bien", "ya pagué la luz", "ponme música para comprar", "borra lo de comprar pan", "recuérdame lo del carro", "me falta tiempo",
    "cuando me paguen los 500 te digo", "la mañana estuvo fría", "ayer tuve junta a las 10", "", "hola Aurora", "quiero comprar una casa algún día, ¿tú qué opinas?",
    "me dio risa", "pagar impuestos es horrible", "di una vuelta de 20 minutos", "me costó 2 horas llegar", "gané 2 a 1 en el fut", "ya no hay agua en la casa", "ya no tengo perro", "trabajo en eso",
    "tengo que ver qué pasa", "pagué 3 facturas", "faltan 5 minutos para la junta", "la máquina 3 se paró a las 10:30", "Juan me debe 200",
]


def test_la_tabla_es_grande_y_cubre_todos_los_lugares():
    assert len({f for f, _ in CLAROS}) >= 30 and len(NO_SE) + len(RESPETA) >= 8 and {x for _, x in CLAROS + RESPETA} == set(LUGARES)


@pytest.mark.parametrize("dicho,donde", CLAROS)
def test_lugar_claro(dicho, donde):
    x = lugar(dicho)
    assert x is not None and x.lugar == donde


@pytest.mark.parametrize("dicho,donde", RESPETA)
def test_lo_que_nombro_la_persona_se_respeta(dicho, donde):
    x = lugar(dicho)
    assert x is not None and x.lugar == donde


@pytest.mark.parametrize("dicho", NO_SE)
def test_con_duda_no_sabe(dicho):
    assert lugar(dicho) is None


# ---------------------------------------------------------------- lo que va a guardar, contra lo que dijo

def de(dicho, texto):
    x = lugar_de(dicho, texto)
    return x and x.lugar


def test_solo_juzga_lo_que_sale_de_lo_que_dijo():
    assert de("hay que comprar croquetas", "comprar croquetas") == COMPRA
    assert de("sí, anótalo", "comprar croquetas") is None
    assert de("hay que comprar croquetas", "el filtro mide 20") is None   # viene de antes en la plática


def test_varias_cosas_en_una_frase_se_miran_por_separado():
    dicho = "mañana a las 8 tengo cita con el dentista, y se me acabó el shampoo. Ah, y gasté 90 pesos en tacos"
    assert de(dicho, "cita con el dentista") == CITA and de(dicho, "shampoo") == COMPRA and de(dicho, "tacos") == GASTO


# ---------------------------------------------------------------- la red, con un Claude falso

def mundo(tmp_path, *respuestas):
    store, gate, caja, hechas = Store(str(tmp_path / "a.db")), ReplyGate(lambda c, t: None), {}, []
    apunta = lambda nombre: Tool(nombre, "", {}, lambda **k: hechas.append((nombre, k)) or "Listo")
    tools = memory_tools(store, gate) + task_tools(store, gate=gate, heard=lambda: caja["a"].heard) + [
        apunta(n) for n in ("set_reminder", "add_event", "anotar_en_abaco", "guardar_idea")]
    a = caja["a"] = Agent(FakeClient(*respuestas), en_su_lugar(tools, lambda: caja["a"], lambda: caja["a"].heard), Config())
    return a, store, hechas


def ultima(a) -> str:
    return a._client.calls[-1]["messages"][-1]["content"][-1]["content"]


@pytest.mark.parametrize("dicho,mal,bien", [
    ("gasté 250 en gasolina", tool("add_note", text="Gastó 250 en gasolina"), tool("anotar_en_abaco", tipo="gasto", monto=250)),
    ("recuérdame mañana a las 8 llevar los papeles", tool("add_note", text="Llevar los papeles mañana a las 8"), tool("set_reminder", text="llevar los papeles", due_iso="2026-12-31T08:00")),
    ("mañana a las 5 tengo junta con el contador", tool("add_task", text="junta con el contador"), tool("add_event", title="Junta con el contador")),
    ("se me ocurrió hacer llaveros de colibrí", tool("add_task", text="hacer llaveros de colibrí"), tool("guardar_idea", texto="llaveros de colibrí")),
    ("me depositaron mil quinientos pesos", tool("remember", text="Le depositaron mil quinientos pesos"), tool("anotar_en_abaco", tipo="ingreso", monto=1500)),
])
def test_lo_mal_puesto_se_corrige_en_la_misma_respuesta(tmp_path, dicho, mal, bien):
    a, store, hechas = mundo(tmp_path, mal, bien, text("Listo, señor."))
    a.handle(dicho)
    corregido = a._trace[1]["content"][0]["content"]
    assert corregido.startswith("NO guardado todavía") and bien.content[0].name in corregido
    assert store.notes() == [] and store.tasks() == [] and store.memories() == [] and [n for n, _ in hechas] == [bien.content[0].name]


def test_un_pendiente_con_dia_dicho_como_nota_no_pierde_el_dia(tmp_path):
    a, store, _ = mundo(tmp_path, tool("add_note", text="llevar la moto a servicio el sábado"), tool("add_task", text="llevar la moto a servicio", dia="2027-01-02"), text("Quedó."))
    a.handle("hay que llevar la moto a servicio el sábado")
    assert store.notes() == [] and store.task_board(__import__("datetime").datetime(2026, 12, 30))["todo"][0]["day"] == "2027-01-02"


def test_si_el_modelo_insiste_se_respeta_y_no_da_vueltas(tmp_path):
    misma = tool("add_note", text="Gastó 250 en gasolina")
    a, store, _ = mundo(tmp_path, misma, misma, text("Anotado."), misma, text("ok"))
    a.handle("gasté 250 en gasolina")
    assert len(store.notes()) == 1 and len(a._client.calls) == 3
    a.handle("gasté 250 en gasolina")   # otro turno: vuelve a avisar
    assert ultima(a).startswith("NO guardado todavía")


@pytest.mark.parametrize("dicho,nota", [("anota una nota: comprar terreno no conviene", "comprar terreno no conviene"),
                                        ("guarda en mis notas que gasté 500 de más", "gastó 500 de más"), ("anota que el filtro mide 20 por 30", "el filtro mide 20 por 30")])
def test_si_pidio_una_nota_queda_en_notas(tmp_path, dicho, nota):
    a, store, _ = mundo(tmp_path, tool("add_note", text=nota), text("Anotado."))
    a.handle(dicho)
    assert len(store.notes()) == 1 and store.tasks() == [] and ultima(a) == "Anoté eso."


@pytest.mark.parametrize("dicho,llamada", [
    ("hoy estuvo pesado el día", tool("add_note", text="día pesado")),
    ("anota que el jueves se cambió el rodillo", tool("add_task", text="revisar el rodillo")),        # «anota» no le quita al modelo lo que decidió
    ("hay que comprar croquetas", tool("add_task", text="croquetas", lista="compras")),
    ("tengo que recoger a los niños a las 2", tool("add_task", text="recoger a los niños", dia="2099-01-01", hora="14:00")),
    ("mi perro se llama Canelo", tool("remember", text="Su perro se llama Canelo")),
])
def test_lo_que_ya_iba_bien_o_no_se_sabe_no_se_toca(tmp_path, dicho, llamada):
    a, *_ = mundo(tmp_path, llamada, text("Listo."))
    a.handle(dicho)
    assert "NO guardado" not in ultima(a)


def test_las_herramientas_que_nombra_existen_en_el_hub():
    from aurora.lugar import GUARDAN, USA
    from aurora.outbox import Outbox
    from aurora.tools import build_tools
    todas = {t.name for t in [*build_tools(None, None, None, None), *task_tools(None), *memory_tools(None), *phone_tools(Outbox(), None)]}
    assert {u[0] for u in USA.values()} <= todas and set(GUARDAN) - {"gcal_add"} <= todas and set(USA) == set(LUGARES)
