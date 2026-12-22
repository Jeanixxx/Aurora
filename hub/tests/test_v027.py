"""0.27: una sola lista (pares repetidos), lo guardado dicho con su día, fechas sin confusión, borrar ≠ tachar, historial,
compras, notas en el orden que se quiera y citas de Google que se mueven o borran."""
from datetime import date, datetime, timedelta


from aurora import when
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.similar import llave, pares, parecidos, suena_a_tarea
from aurora.store import Store, origen
from aurora.tools import build_tools, memory_tools, task_tools

NOW = datetime(2026, 12, 21, 7, 12)   # lunes
LATE_NIGHT = datetime(2026, 12, 22, 0, 30)   # martes, de madrugada


def tool(tools, name):
    return next(t for t in tools if t.name == name).fn


# ---- fechas dichas como las dice una persona

def test_dates_are_said_with_the_day_of_the_week():
    assert when.fecha(date(2026, 12, 22)) == "martes 22 de diciembre"
    assert when.momento(datetime(2026, 12, 22, 9, 0)) == "martes 22 de diciembre a las 9:00"
    assert when.momento(datetime(2026, 12, 27, 17, 5)) == "domingo 27 de diciembre a las 17:05"


def test_the_clock_names_today_and_tomorrow():
    line = when.reloj(NOW, "America/Mexico_City")
    assert "lunes 21 de diciembre de 2026" in line and "martes 22 de diciembre" in line and "7:12" in line
    assert "madrugada" not in line


def test_after_midnight_the_clock_warns_about_tomorrow():
    line = when.reloj(LATE_NIGHT, "America/Mexico_City")
    assert "madrugada" in line and "martes 22" in line and "miércoles 23" in line


def test_tomorrow_said_after_midnight_is_doubtful_only_for_the_next_day():
    assert when.manana_dudoso(date(2026, 12, 23), "recuérdame mañana a las 9", LATE_NIGHT)
    assert not when.manana_dudoso(date(2026, 12, 22), "recuérdame mañana a las 9", LATE_NIGHT)
    assert not when.manana_dudoso(date(2026, 12, 23), "recuérdame el martes a las 9", LATE_NIGHT)
    assert not when.manana_dudoso(date(2026, 12, 22), "recuérdame mañana a las 9", NOW)
    assert not when.manana_dudoso(date(2026, 12, 23), "pasado mañana a las 9", LATE_NIGHT)


def test_a_time_already_gone_is_noticed():
    assert when.ya_paso(NOW - timedelta(minutes=5), NOW)
    assert not when.ya_paso(NOW + timedelta(minutes=5), NOW)
    assert not when.ya_paso(NOW - timedelta(seconds=30), NOW)   # un minuto de gracia


# ---- ¿la misma cosa?

def test_similar_texts_are_the_same_thing():
    assert parecidos("Llevar factura a mi tía", "llevarle la factura a la tía")
    assert parecidos("Comprar espuma para colchón", "comprar espuma colchon")
    assert parecidos("Ir por las cosas a casa de amorcita", "ir por las cosas a casa de amorcita")
    assert not parecidos("Comprar espuma para colchón", "Comprar listón")
    assert not parecidos("Llamar a Oswaldo", "Llevar material a Oswaldo")
    assert not parecidos("", "algo")


def test_something_to_do_is_told_apart_from_a_fact():
    assert suena_a_tarea("Comprar espuma para el colchón")
    assert suena_a_tarea("tengo que llevarle la factura a mi tía")
    assert suena_a_tarea("Hay que desparasitar a los gatos")
    assert not suena_a_tarea("La máquina K2 terminó su preventivo a las 17:03")
    assert not suena_a_tarea("Wendy está guardada como amorcita")


def test_pairs_are_found_and_the_ones_said_distinct_are_left_out():
    items = [{"kind": "task", "id": 1, "text": "llevar factura a la tía", "when": None},
             {"kind": "reminder", "id": 4, "text": "Llevarle la factura a mi tía", "when": "2026-12-22T09:00"},
             {"kind": "task", "id": 2, "text": "desparasitar gatos", "when": None}]
    found = pares(items, set())
    assert len(found) == 1 and {found[0]["a"]["id"], found[0]["b"]["id"]} == {1, 4}
    assert found[0]["key"] == llave(items[1], items[0]) == "reminder:4|task:1"
    assert pares(items, {"reminder:4|task:1"}) == []


# ---- lo guardado se dice con su día; lo que ya pasó o es dudoso se pregunta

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


def test_a_reminder_is_confirmed_with_its_day_and_time(tmp_path):
    store, sched, _, tools = world(tmp_path)
    out = tool(tools, "set_reminder")(text="llevar factura", due_iso="2026-12-22T09:00:00")
    assert "martes 22 de diciembre a las 9:00" in out and sched.pending()[0].text == "llevar factura"


def test_a_one_time_reminder_in_the_past_goes_to_the_next_sensible_time(tmp_path):
    # 0.30: ya no se pregunta; a las 7:12 «a las 6» es la tarde de hoy
    store, sched, _, tools = world(tmp_path)
    out = tool(tools, "set_reminder")(text="agua", due_iso="2026-12-21T06:00:00")
    assert not out.startswith("NO") and sched.pending()[0].due == datetime(2026, 12, 21, 18, 0)


def test_tomorrow_after_midnight_is_today_after_sleeping(tmp_path):
    store, sched, _, tools = world(tmp_path, now=LATE_NIGHT, heard="recuérdame mañana a las 9 llevar la factura")
    out = tool(tools, "set_reminder")(text="llevar factura", due_iso="2026-12-23T09:00:00")
    assert "martes 22 de diciembre" in out and sched.pending()[0].due == datetime(2026, 12, 22, 9, 0)
    ok = tool(tools, "set_reminder")(text="otra factura", due_iso="2026-12-23T09:00:00", confirmado_dia=True)
    assert "miércoles 23 de diciembre" in ok


def test_a_task_like_an_open_reminder_is_not_doubled(tmp_path):
    store, sched, _, tools = world(tmp_path)
    tool(tools, "set_reminder")(text="Llevarle la factura a mi tía", due_iso="2026-12-22T09:00:00")
    out = tool(tools, "add_task")(text="llevar factura a la tía")
    assert out.startswith("NO guardado") and "Llevarle la factura a mi tía" in out and store.tasks() == []
    assert "Lo puse" in tool(tools, "add_task")(text="llevar factura a la tía", es_otra=True)


def test_a_reminder_like_an_open_task_is_not_doubled(tmp_path):
    store, sched, _, tools = world(tmp_path)
    tid = store.add_task("comprar espuma para colchón")
    out = tool(tools, "set_reminder")(text="comprar espuma colchón", due_iso="2026-12-22T16:30:00")
    # 0.30.1: se pregunta otra vez (en 0.30 el pendiente tomaba la hora sin preguntar)
    assert out.startswith("NO guardado") and f"#{tid}" in out and sched.pending() == [] and not store.task_item(tid)["time"]


def test_a_task_is_confirmed_with_its_day(tmp_path):
    store, _, _, tools = world(tmp_path)
    out = tool(tools, "add_task")(text="desparasitar gatos", dia="2026-12-22")
    assert "martes 22 de diciembre" in out


# ---- borrar no es tachar

def test_tacha_never_confirms_a_delete():
    from aurora.reply_gate import ReplyGate as G
    assert G._kind("tacha", "undo") != "yes" and G._kind("táchalo", "undo") != "yes"
    assert G._kind("sí bórralo", "undo") == "yes"


def test_a_finished_task_can_be_deleted_by_voice_and_the_count_is_checked(tmp_path):
    store, _, gate, tools = world(tmp_path)
    tid = store.add_task("pintar")
    store.complete_task(tid, NOW)
    q = tool(tools, "delete_task")(ids=[tid])
    assert q.startswith("NO borrado todavía")
    assert gate.answer("sí") == "sent" and store.task_item(tid) is None
    from aurora.reply_gate import say
    assert say(gate.last_ok, gate.last_run_id) == "Listo, borrado."
    assert say(gate.last_ok, "0").startswith("No se borró nada")


def test_a_done_reminder_can_be_deleted_by_voice(tmp_path):
    store, sched, gate, tools = world(tmp_path)
    rid = sched.schedule("agua", datetime(2026, 12, 22, 9, 0))
    sched.complete(rid, NOW)
    assert tool(tools, "delete_reminders")(ids=[rid]).startswith("NO borrado todavía")
    gate.answer("sí")
    assert store.reminder_any(rid) is None


# ---- notas que suenan a tarea

def test_a_note_that_sounds_like_a_task_goes_where_it_belongs(tmp_path):
    store, _, _, tools = world(tmp_path)
    out = tool(tools, "add_note")(text="comprar espuma para el colchón")
    assert "compras" in out and store.note_items() == []
    assert tool(tools, "add_note")(text="comprar espuma para el colchón", es_nota=True) == "Anoté eso."
    assert tool(tools, "add_note")(text="K2 terminó a las 17:03") == "Anoté eso."


# ---- compras

def test_shopping_is_a_list_inside_tasks(tmp_path):
    store, _, _, tools = world(tmp_path)
    tool(tools, "add_task")(text="espuma para colchón", lista="compras")
    tool(tools, "add_task")(text="desparasitar gatos")
    board = store.task_board(NOW)
    assert {t["text"]: t["list"] for t in board["todo"]} == {"espuma para colchón": "compras", "desparasitar gatos": None}
    only = tool(tools, "list_tasks")(lista="compras")
    assert "espuma" in only and "gatos" not in only


# ---- historial

def test_each_change_is_kept_with_where_it_came_from(tmp_path):
    store, sched, _, _ = world(tmp_path)
    with origen("voz"):
        tid = store.add_task("entregar pieza Jetta", "2027-01-05")
    store.schedule_task(tid, "2027-01-04", "09:00")
    store.complete_task(tid, NOW)
    lines = store.history("task", tid)
    assert [h["origin"] for h in lines] == ["voz", "pantalla", "pantalla"]
    assert "creado" in lines[0]["what"] and "lunes 4 de enero a las 9:00" in lines[1]["what"] and "hecho" in lines[2]["what"]
    store.delete_tasks([tid])
    assert any("borrado" in h["what"] and "Jetta" in h["what"] for h in store.history_find("jetta"))


def test_history_tool_answers_what_changed(tmp_path):
    store, sched, _, tools = world(tmp_path)
    rid = sched.schedule("junta de mantenimiento", datetime(2026, 12, 22, 9, 0))
    sched.edit(rid, due=datetime(2026, 12, 22, 10, 0))
    out = tool(tools, "historial")(buscar="junta")
    assert "junta de mantenimiento" in out and "10:00" in out


# ---- notas en el orden que se quiera

def test_a_note_can_be_moved_before_another(tmp_path):
    store, *_ = world(tmp_path)
    a, b, c = (store.add_note(t) for t in ("a", "b", "c"))
    assert [n["text"] for n in store.note_items()] == ["c", "b", "a"]
    assert store.move_note(a, c)
    assert [n["text"] for n in store.note_items()] == ["a", "c", "b"]
    assert store.move_note(c, None)
    assert [n["text"] for n in store.note_items()] == ["a", "b", "c"]
    assert not store.move_note(99, a)


# ---- rutas nuevas

def test_duplicate_routes_list_pairs_and_keep_the_chosen_one(tmp_path):
    from tests.test_phases import client
    c, store, sched, _ = client(tmp_path)
    rid = sched.schedule("Llevarle la factura a mi tía", datetime.now() + timedelta(days=1))
    tid = store.add_task("llevar factura a la tía")
    pairs = c.get("/duplicates").json()["pairs"]
    assert len(pairs) == 1 and pairs[0]["key"] == f"reminder:{rid}|task:{tid}"
    r = c.post("/duplicates/resolve", json={"key": pairs[0]["key"], "keep": {"kind": "task", "id": tid}}).json()
    assert r["deleted"] == {"kind": "reminder", "id": rid}
    item = store.task_item(tid)
    assert sched.get(rid) is None and item["day"] is not None and item["time"] is not None   # el pendiente se quedó con la hora
    assert c.get("/duplicates").json()["pairs"] == []


def test_two_things_said_distinct_are_not_shown_again(tmp_path):
    from tests.test_phases import client
    c, store, sched, _ = client(tmp_path)
    sched.schedule("comprar espuma colchón", datetime.now() + timedelta(days=1))
    store.add_task("comprar espuma para colchón")
    key = c.get("/duplicates").json()["pairs"][0]["key"]
    assert c.post("/duplicates/resolve", json={"key": key, "distinct": True}).json()["ok"]
    assert c.get("/duplicates").json()["pairs"] == [] and len(store.tasks()) == 1 and len(sched.pending()) == 1


def test_history_and_note_move_routes(tmp_path):
    from tests.test_phases import client
    c, store, sched, _ = client(tmp_path)
    a, b = store.add_note("a"), store.add_note("b")
    assert c.post(f"/notes/{a}/move", json={"before": b}).json()["ok"]
    assert [n["text"] for n in c.get("/notes").json()["notes"]] == ["a", "b"]
    tid = c.post("/tasks", json={"text": "espuma", "list": "compras"}).json()["id"]
    assert c.get("/board").json()["tasks"]["todo"][0]["list"] == "compras"
    hist = c.get(f"/history/task/{tid}").json()["items"]
    assert hist and hist[0]["origin"] == "pantalla" and "creado" in hist[0]["what"]


def test_offline_queue_moves_a_note_before_one_made_offline(tmp_path):
    from aurora.sync import Sync
    store = Store(str(tmp_path / "a.db"))
    sched = Scheduler(store, lambda r, done: None)
    old = store.add_note("vieja")
    out = Sync(store, sched).apply([
        {"seq": 1, "kind": "note", "op": "add", "id": -1, "data": {"text": "nueva"}},
        {"seq": 2, "kind": "note", "op": "move", "id": old, "data": {"before": -1}},
        {"seq": 3, "kind": "task", "op": "add", "id": -2, "data": {"text": "jabón", "list": "compras"}},
    ], "tel", NOW)
    assert all(r["ok"] for r in out["results"])
    assert [n["text"] for n in store.note_items()] == ["vieja", "nueva"]
    assert store.task_board(NOW)["todo"][0]["list"] == "compras"
    with origen("sin_conexion"):
        pass


def test_a_google_event_is_moved_or_deleted_only_after_yes(tmp_path):
    import httpx
    from tests.test_google import make
    c, fake = make(tmp_path, {("GET", "/events/e1"): {"id": "e1", "summary": "Junta", "start": {"dateTime": "2026-12-22T09:00:00-06:00"}},
                              ("PATCH", "/events/e1"): {"id": "e1"}, ("DELETE", "/events/e1"): lambda r: httpx.Response(204)})
    gate = ReplyGate(lambda ch, t: None)
    tools = {t.name: t.fn for t in c.edit_tools(gate)}
    q = tools["gcal_mover"](cita="e1", start_iso="2026-12-22T10:00", end_iso="2026-12-22T11:00")
    assert q.startswith("NO movida") and "martes 22 de diciembre a las 10:00" in q
    assert not any(r.method == "PATCH" for r in fake.calls)
    assert gate.answer("sí") == "sent" and any(r.method == "PATCH" for r in fake.calls)
    assert tools["gcal_borrar"](cita="e1").startswith("NO borrada")
    gate.answer("sí, bórrala")
    assert any(r.method == "DELETE" for r in fake.calls)
