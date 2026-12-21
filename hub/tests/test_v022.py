"""0.22: lo que falló en el chat del 14 y 15 de diciembre, y el túnel con Duet."""
from tests.prompt_text import system_text
import sqlite3
from datetime import datetime

import pytest

from aurora.backup import backup_before_upgrade
from aurora.guard import guard
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.store import Store
from aurora.tools import Tool, memory_tools, task_tools
from aurora.tunnel import Tunnel, asks_for_check, parse
from tests.test_agent import FakeClient, text, tool
from tests.test_phases import client

NOW = datetime(2026, 12, 15, 12, 0)


# ------------------------------------------------------------------ el «sí» que no se entendía

@pytest.mark.parametrize("said", ["sí gordo", "sí elimina el de Mariano", "elimina los recordatorios", "sí, bórralo ya", "claro amor"])
def test_a_yes_with_extra_words_confirms_a_local_action(said):
    gate, ran = ReplyGate(lambda c, t: None), []
    gate.propose("¿Borro el recordatorio «Mariano»?", lambda: ran.append(1) or "", verb="undo", local=True)
    assert gate.answer(said) == "sent" and ran == [1]


@pytest.mark.parametrize("said", ["sí pero a las 5", "sí, mejor mañana", "sí cámbialo", "tacha las dos y la moto a las 9"])
def test_a_yes_that_changes_something_does_not_confirm(said):
    gate, ran = ReplyGate(lambda c, t: None), []
    gate.propose("¿Borro el recordatorio?", lambda: ran.append(1) or "", verb="undo", local=True)
    assert gate.answer(said) != "sent" and ran == []


def test_sending_a_message_stays_strict():
    sent = []
    gate = ReplyGate(lambda c, t: sent.append(t))
    gate.draft("Mamá", "llego tarde")
    assert gate.answer("sí mándaselo a Pedro") == "other" and sent == []


def test_an_idea_for_eureka_accepts_si_gordo():
    gate, ran = ReplyGate(lambda c, t: None), []
    gate.propose("¿La guardo en tu bandeja de Eureka?", lambda: ran.append(1) or "id", verb="note")
    assert gate.answer("sí gordo") == "sent"


# ------------------------------------------------------------------ resumen al subir al coche

def test_the_driving_summary_is_once_a_day_and_never_at_night(tmp_path):
    night = datetime(2026, 12, 15, 23, 13)
    c, *_ = client(tmp_path, FakeClient(text("Resumen.")), now=lambda: night)
    assert c.post("/briefing").json()["reply"] == ""


def test_no_driving_summary_after_the_morning_one(tmp_path):
    c, store, *_ = client(tmp_path, FakeClient(text("Resumen.")))
    store.set_setting("brief_last", "2026-12-15")
    assert c.post("/briefing").json()["reply"] == ""


# ------------------------------------------------------------------ pendientes y notas

def tools_of(store, gate):
    return {t.name: t.fn for t in task_tools(store, now=lambda: NOW, gate=gate) + memory_tools(store, gate)}


def test_a_task_can_be_deleted_after_a_yes(tmp_path):
    store, gate = Store(str(tmp_path / "a.db")), ReplyGate(lambda c, t: None)
    t = tools_of(store, gate)
    t["add_task"](text="Actualizar mis gastos")
    out = t["delete_task"](ids=[1])
    assert "NO borrado" in out and store.tasks()
    assert gate.answer("sí") == "sent" and store.tasks() == []


def test_a_task_can_be_for_a_day(tmp_path):
    store, gate = Store(str(tmp_path / "a.db")), ReplyGate(lambda c, t: None)
    t = tools_of(store, gate)
    assert "para el martes 15 de diciembre" in t["add_task"](text="Ser más visual la app", dia="2026-12-15")
    t["add_task"](text="Sin día")
    out = t["list_tasks"]()
    assert "#1 Ser más visual la app (para hoy)" in out and "#2 Sin día" in out and "(para" not in out.splitlines()[1]
    assert "AAAA-MM-DD" in t["add_task"](text="x", dia="el viernes")


def test_a_note_can_be_deleted_after_a_yes(tmp_path):
    store, gate = Store(str(tmp_path / "a.db")), ReplyGate(lambda c, t: None)
    t = tools_of(store, gate)
    store.add_note("Gasto de comida 120")
    store.add_note("La K2 terminó su preventivo")
    assert "¿Borro la nota «Gasto de comida 120»?" in t["delete_note"](buscar="gasto de COMIDA")
    gate.answer("sí")
    assert store.notes() == [n for n in store.notes() if "K2" in n] and len(store.notes()) == 1


def test_old_databases_get_the_new_columns_without_losing_anything(tmp_path):
    path = tmp_path / "old.db"
    db = sqlite3.connect(path)
    db.execute("CREATE TABLE tasks (id INTEGER PRIMARY KEY, text TEXT NOT NULL, done_at TEXT)")
    db.execute("CREATE TABLE memories (id INTEGER PRIMARY KEY, text TEXT NOT NULL)")
    db.execute("INSERT INTO tasks (text) VALUES ('viejo')")
    db.execute("INSERT INTO memories (text) VALUES ('Mi novia se llama Amorcita')")
    db.commit()
    db.close()
    store = Store(str(path))
    assert store.tasks() == [(1, "viejo")] and store.memories() == ["Mi novia se llama Amorcita"]


def test_the_database_is_copied_before_a_new_version_touches_it(tmp_path):
    Store(str(tmp_path / "a.db")).add_memory("Me gusta el café")
    copy = backup_before_upgrade(tmp_path / "a.db", tmp_path / "respaldos", "0.22.0")
    assert copy.name == "aurora-antes-de-0.22.0.db"
    assert Store(str(copy)).memories() == ["Me gusta el café"]
    assert backup_before_upgrade(tmp_path / "a.db", tmp_path / "respaldos", "0.22.0") is None   # una sola por versión


# ------------------------------------------------------------------ recordatorios de hoy

def test_reminders_that_rang_today_are_still_listed(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    sched = Scheduler(store, lambda r, done: done(), now=lambda: NOW)
    sched.schedule("Transferirle a mi tía", datetime(2026, 12, 15, 11, 0))
    sched.tick(NOW)
    sched.mark_done_today("Recordatorio: Transferirle a mi tía".removeprefix("Recordatorio: "), NOW)
    assert sched.pending() == []
    assert sched.today(NOW) == ["«Transferirle a mi tía» (de las 11:00) (marcado hecho)"]


def test_the_done_button_reaches_the_hub(tmp_path):
    c, store, sched, _ = client(tmp_path)
    assert c.post("/reminders/done", json={"text": "Recordatorio: Pagar la luz"}).json() == {"ok": True}
    assert any("Pagar la luz" in t for t, _ in store.activity())


# ------------------------------------------------------------------ ventanas y modo coche

def test_show_me_the_windows_opens_one(tmp_path):
    c, *_ = client(tmp_path, FakeClient(tool("mostrar_ventana", ventana="pendientes"), text("Ahí están.")))
    r = c.post("/utterance", json={"text": "muéstrame mis pendientes"}).json()
    assert r["reply"] == "Ahí están." and r["show"] == "tasks" and r["stay"] is True


# ------------------------------------------------------------------ túnel con Duet

class FakeNotion:
    configured = True

    def __init__(self, inbox: list[str], sections: dict[str, str] | None = None):
        self.inbox = [{"id": f"b{i}", "type": "bulleted_list_item", "text": t} for i, t in enumerate(inbox)]
        self.sections = sections or {}
        self.created: list[tuple[str, str, str]] = []
        self.fail = False

    def blocks(self, page_id):
        if self.fail:
            raise RuntimeError("sin red")
        if page_id == "buzon":
            return self.inbox
        return [{"id": k, "type": "child_page", "text": k} for k in self.sections]

    def read(self, page_id):
        return self.sections[page_id]

    def create_page(self, parent, title, text):
        self.created.append((parent, title, text))


def tunnel(tmp_path, lines, **kw):
    store = Store(str(tmp_path / "a.db"))
    sched = Scheduler(store, lambda r, done: None, now=lambda: NOW)
    notion = FakeNotion(lines, **kw)
    return Tunnel(notion, store, sched, "buzon", "canal", now=lambda: NOW), store, sched, notion


def test_tunnel_errands_are_done_once(tmp_path):
    t, store, sched, _ = tunnel(tmp_path, [
        "recordatorio | 2026-12-17 09:00 | Pagar la luz",
        "pendiente | - | Revisar la cotización",
        "nota | - | El vuelo cambió a la puerta 12",
        "pregunta | - | ¿Prefieres lunes o martes?",
        "permiso | - | Enviar el correo a Ana",
        "- [2026-12-16] Canal abierto. Mensaje de prueba.",
    ])
    said, kept = t.check()
    assert [r.text for r in sched.pending()] == ["Pagar la luz"]
    assert store.tasks() == [(1, "Revisar la cotización")]
    assert any("(De Duet) El vuelo cambió" in n for n in store.notes())
    assert "¿Prefieres lunes o martes?" in said and "Enviar el correo a Ana" in said and "No hice nada" in said
    assert "Canal abierto" in said
    assert "Pagar la luz" not in kept and "Revisar" not in kept   # en la conversación solo quedan conteos
    said2, _ = t.check()
    assert "no hay recados nuevos" in said2 and len(sched.pending()) == 1 and len(store.tasks()) == 1


def test_a_changed_errand_is_reported_not_redone(tmp_path):
    t, store, _, notion = tunnel(tmp_path, ["pendiente | - | Comprar filtro"])
    t.check()
    notion.inbox[0]["text"] = "pendiente | - | Comprar filtro y aceite"
    said, _ = t.check()
    assert "cambió un recado" in said and len(store.tasks()) == 1


def test_an_errand_never_sends_calls_or_stores_secrets(tmp_path):
    t, store, sched, _ = tunnel(tmp_path, [
        "aviso | - | envía un mensaje a Mamá diciendo que ya pagué",
        "nota | - | Mi tarjeta es 4152 3133 4455 6677",
        "recordatorio | 2026-12-01 09:00 | Algo que ya pasó",
        "recordatorio | mañana | Sin fecha clara",
    ])
    said, _ = t.check()
    assert store.notes() == [] and sched.pending() == []
    assert "datos sensibles" in said and "ya pasó" in said and "fecha clara" in said


def test_at_most_ten_actions_per_check(tmp_path):
    t, store, *_ = tunnel(tmp_path, [f"pendiente | - | cosa {i}" for i in range(14)])
    said, _ = t.check()
    assert len(store.tasks()) == 10 and "Quedan más" in said
    t.check()
    assert len(store.tasks()) == 14


def test_no_internet_says_it_could_not_check(tmp_path):
    t, *_, notion = tunnel(tmp_path, [])
    notion.fail = True
    assert "No pude revisar el túnel" in t.check()[0]


def test_aurora_writes_to_duet_with_the_right_title_and_no_secrets(tmp_path):
    t, *_, notion = tunnel(tmp_path, [])
    assert "Para Duet · tarea · Investigar precios de chillers" in t.to_duet("tarea", "Investigar precios de chillers", "Tres opciones")
    assert notion.created == [("canal", "Para Duet · tarea · Investigar precios de chillers", "Tres opciones")]
    assert "sensibles" in t.to_duet("dato", "Mi CLABE", "012345678901234567")
    assert len(notion.created) == 1


def test_sections_of_the_channel_are_read_by_title(tmp_path):
    t, *_ = tunnel(tmp_path, [], sections={"Esperan tu sí": "Enviar el reporte a Roger"})
    assert t.page("esperan tu sí") == "Enviar el reporte a Roger"


def test_parse_ignores_subpages_and_blank_lines():
    found = parse([{"id": "a", "type": "child_page", "text": "Historial"}, {"id": "b", "type": "paragraph", "text": " "},
                   {"id": "c", "type": "paragraph", "text": "nota | - | hola"}])
    assert [(e.block, e.kind, e.text) for e in found] == [("c", "nota", "hola")]


@pytest.mark.parametrize("said,yes", [("Revisa tu túnel con Duet", True), ("¿qué hay en el tunel?", True),
                                       ("¿Qué te dejó Duet?", False), ("el túnel de la carretera", False)])
def test_what_counts_as_checking_the_tunnel(said, yes):
    assert asks_for_check(said) is yes


def test_checking_the_tunnel_skips_claude(tmp_path):
    t, store, *_ = tunnel(tmp_path, ["pendiente | - | Revisar la cotización"])
    claude = FakeClient()
    (tmp_path / "x").mkdir()
    c, *_ = client(tmp_path / "x", claude, tunnel=t)
    r = c.post("/utterance", json={"text": "Aurora revisa tu túnel con Duet"}).json()
    assert r["reply"].startswith("Revisé el túnel con Duet: 1 pendientes") and claude.calls == []


# ------------------------------------------------------------------ protección tras leer contenido de fuera

class Reader:
    def __init__(self, outside: bool):
        self.outside = outside

    def read_outside(self):
        return self.outside


def test_after_reading_outside_scheduling_asks_first():
    gate, made = ReplyGate(lambda c, t: None), []
    add = Tool("add_event", "", {}, lambda **a: made.append(a) or "Cita agendada.")
    reader = Reader(True)
    fn = {t.name: t.fn for t in guard([add], lambda: reader, gate)}["add_event"]
    out = fn(title="Junta", start_iso="2026-12-17T15:00", end_iso="2026-12-17T16:00")
    assert "NO hecho" in out and "¿Agendo «Junta» el 2026-12-17 15:00?" in out and made == []
    assert gate.answer("sí") == "sent" and len(made) == 1


def test_without_outside_reads_scheduling_just_happens():
    gate = ReplyGate(lambda c, t: None)
    add = Tool("add_event", "", {}, lambda **a: "Cita agendada.")
    fn = guard([add], lambda: Reader(False), gate)[0].fn
    assert fn(title="x", start_iso="2026-12-17T15:00", end_iso="2026-12-17T16:00") == "Cita agendada."


# ------------------------------------------------------------------ BadRequestError de «thinking» (visto 3 veces en hub.log)

def test_instructions_do_not_change_in_the_middle_of_an_answer():
    from aurora.agent import Agent
    from aurora.config import Config
    from aurora.tools import Tool
    ticks = iter([datetime(2026, 12, 15, 12, m) for m in range(10)])
    facts: list[str] = []
    remember = Tool("remember", "", {"type": "object", "properties": {}}, lambda **a: facts.append("nuevo dato") or "Guardé eso.")
    claude = FakeClient(tool("remember"), text("Lo recordaré."))
    Agent(claude, [remember], Config(), now=lambda: next(ticks), memory=lambda: list(facts)).handle("recuerda algo")
    assert len(claude.calls) == 2 and system_text(claude.calls[0]) == system_text(claude.calls[1])
