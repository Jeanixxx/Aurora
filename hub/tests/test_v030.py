"""0.30: Aurora supone en lugar de preguntar (horas de madrugada, horas que ya pasaron, «mañana» de madrugada y notas que
son pendientes). Lo que sigue preguntando: enviar, dinero, borrar, contactos dudosos y (0.30.1) algo parecido a lo ya anotado."""
from datetime import datetime

from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.store import Store
from aurora.supuestos import decidir_hora, mismo_texto
from aurora.tools import build_tools, memory_tools, task_tools

NOW = datetime(2026, 12, 21, 14, 0)          # lunes 2 de la tarde
LATE_NIGHT = datetime(2026, 12, 22, 0, 30)   # martes, de madrugada


def tool(tools, name):
    return next(t for t in tools if t.name == name).fn


def world(tmp_path, now=NOW, heard=""):
    store = Store(str(tmp_path / "a.db"), now=lambda: now)
    sched = Scheduler(store, lambda r, done: None, now=lambda: now)
    gate = ReplyGate(lambda c, t: None)
    from aurora.calendar import FakeCalendar
    from aurora.config import Config
    from aurora.inbox import Inbox
    tools = (build_tools(sched, Inbox(Config()), FakeCalendar(), gate, heard=lambda: heard, now=lambda: now)
             + task_tools(store, now=lambda: now, gate=gate, heard=lambda: heard) + memory_tools(store, gate))
    return store, sched, gate, tools


# ---- la hora que tiene sentido

def test_an_early_hour_nobody_said_becomes_the_afternoon():
    h = decidir_hora(datetime(2026, 12, 22, 4, 0), "recuérdame a las 4 ir por las placas", NOW)
    assert h.when == datetime(2026, 12, 22, 16, 0) and "tarde" in h.aviso


def test_an_early_hour_that_was_said_stays():
    for said in ("a las 4 de la madrugada", "a las 4 de la mañana", "a las 4 am", "temprano a las 4"):
        assert decidir_hora(datetime(2026, 12, 22, 4, 0), said, NOW) == decidir_hora(datetime(2026, 12, 22, 4, 0), said, NOW)
        assert decidir_hora(datetime(2026, 12, 22, 4, 0), said, NOW).when.hour == 4
    assert decidir_hora(datetime(2026, 12, 22, 4, 0), "a las 4", NOW, confirmado_madrugada=True).when.hour == 4


def test_a_morning_hour_that_passed_today_becomes_tonight():
    h = decidir_hora(datetime(2026, 12, 21, 8, 0), "recuérdame a las 8 sacar la basura", NOW)
    assert h.when == datetime(2026, 12, 21, 20, 0) and h.aviso


def test_an_hour_that_passed_for_good_goes_to_tomorrow():
    h = decidir_hora(datetime(2026, 12, 21, 13, 0), "a la 1 de la tarde", NOW)
    assert h.when == datetime(2026, 12, 22, 13, 0) and "mañana" in h.aviso


def test_a_repeating_reminder_is_never_moved_for_being_past():
    h = decidir_hora(datetime(2026, 12, 21, 13, 0), "todos los días a la 1", NOW, se_repite=True)
    assert h.when == datetime(2026, 12, 21, 13, 0) and h.aviso == ""


def test_tomorrow_after_midnight_means_today_after_sleeping():
    h = decidir_hora(datetime(2026, 12, 23, 9, 0), "recuérdame mañana a las 9 llevar la factura", LATE_NIGHT)
    assert h.when == datetime(2026, 12, 22, 9, 0) and "hoy" in h.aviso


def test_a_normal_hour_is_left_alone():
    h = decidir_hora(datetime(2026, 12, 22, 9, 0), "mañana a las 9", NOW)
    assert h.when == datetime(2026, 12, 22, 9, 0) and h.aviso == ""


def test_same_text_ignores_accents_case_and_filler():
    assert mismo_texto("Llamar a mamá", "llamar mama")
    assert not mismo_texto("Llamar a mamá", "Llamar a papá")


# ---- las herramientas ya no preguntan

def test_set_reminder_saves_an_unsaid_early_hour_as_afternoon(tmp_path):
    store, sched, _, tools = world(tmp_path, heard="recuérdame a las 4 ir por las placas")
    out = tool(tools, "set_reminder")(text="ir por las placas", due_iso="2026-12-22T04:00:00")
    assert not out.startswith("NO") and sched.pending()[0].due == datetime(2026, 12, 22, 16, 0)


def test_set_reminder_in_the_past_is_saved_for_the_next_sensible_time(tmp_path):
    store, sched, _, tools = world(tmp_path, heard="a las 8 sacar la basura")
    out = tool(tools, "set_reminder")(text="sacar la basura", due_iso="2026-12-21T08:00:00")
    assert not out.startswith("NO") and sched.pending()[0].due == datetime(2026, 12, 21, 20, 0)


# 0.30.1: lo parecido a lo ya anotado vuelve a preguntarse (Jean, 22 dic: «Vuelve a preguntarte»), como eligió el 21 de dic.
# Lo demás de 0.30 (la hora, el día, dónde va una nota) se sigue suponiendo sin preguntar.

def test_a_reminder_said_twice_is_asked_not_doubled(tmp_path):
    store, sched, _, tools = world(tmp_path)
    tool(tools, "set_reminder")(text="pagar la luz", due_iso="2026-12-22T17:00:00")
    out = tool(tools, "set_reminder")(text="Pagar la luz", due_iso="2026-12-22T17:00:00")
    assert out.startswith("NO guardado") and "Pregúntale" in out and len(sched.pending()) == 1
    assert tool(tools, "set_reminder")(text="Pagar la luz", due_iso="2026-12-22T17:00:00", es_otra=True).startswith("Recordatorio #")
    assert len(sched.pending()) == 2


def test_the_same_thing_at_another_hour_is_asked_first(tmp_path):
    # «la pastilla a las 8 y a las 8 de la noche»: Aurora pregunta; si él dice que es otra, se guardan las dos
    store, sched, _, tools = world(tmp_path)
    tool(tools, "set_reminder")(text="tomar la pastilla", due_iso="2026-12-22T08:00:00")
    out = tool(tools, "set_reminder")(text="tomar la pastilla", due_iso="2026-12-22T20:00:00")
    assert out.startswith("NO guardado") and len(sched.pending()) == 1
    tool(tools, "set_reminder")(text="tomar la pastilla", due_iso="2026-12-22T20:00:00", es_otra=True)
    assert len(sched.pending()) == 2


def test_a_reminder_like_an_open_task_is_asked_and_the_task_is_left_alone(tmp_path):
    store, sched, _, tools = world(tmp_path)
    tid = store.add_task("comprar espuma para colchón")
    out = tool(tools, "set_reminder")(text="comprar espuma colchón", due_iso="2026-12-22T16:30:00")
    item = store.task_item(tid)
    assert out.startswith("NO guardado") and f"id {tid}" in out and "reprogramar_pendiente" in out
    assert sched.pending() == [] and not item["day"] and not item["time"]


def test_a_task_like_an_open_reminder_is_asked_not_doubled(tmp_path):
    store, sched, _, tools = world(tmp_path)
    tool(tools, "set_reminder")(text="Llevarle la factura a mi tía", due_iso="2026-12-22T09:00:00")
    out = tool(tools, "add_task")(text="llevar factura a la tía")
    assert out.startswith("NO guardado") and "Llevarle la factura a mi tía" in out and store.tasks() == []


def test_the_question_about_a_twin_comes_with_what_was_understood_of_the_hour(tmp_path):
    # la hora se sigue suponiendo: si pregunta por lo parecido, ya dice la hora que entendió
    store, sched, _, tools = world(tmp_path, heard="recuérdame a las 4 ir por las placas")
    tool(tools, "set_reminder")(text="ir por las placas", due_iso="2026-12-22T16:00:00")
    out = tool(tools, "set_reminder")(text="ir por las placas", due_iso="2026-12-23T04:00:00")
    assert out.startswith("NO guardado") and "4 de la tarde" in out and len(sched.pending()) == 1


def test_a_note_that_is_a_purchase_goes_to_the_shopping_list(tmp_path):
    store, _, _, tools = world(tmp_path)
    out = tool(tools, "add_note")(text="comprar espuma para el colchón")
    assert store.note_items() == [] and "?" not in out
    (tid, name), = store.tasks()
    assert store.task_item(tid)["list"] == "compras" and "espuma" in name


def test_a_note_that_is_a_chore_goes_to_pending(tmp_path):
    store, _, _, tools = world(tmp_path)
    out = tool(tools, "add_note")(text="llamar al de la refrigeración")
    assert store.note_items() == [] and store.tasks() and "?" not in out
    assert tool(tools, "add_note")(text="K2 terminó a las 17:03") == "Anoté eso."
