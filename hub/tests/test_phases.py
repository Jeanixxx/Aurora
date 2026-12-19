"""Fases 2 a 4: avisos dentro del teléfono, resumen diario, Ábaco, avisos del banco y pantalla «Hoy»."""
import json
import threading
import time
from datetime import datetime, timedelta

from aurora.bank import detect_charge
from aurora.daily import DailySummary, daily_tools
from aurora.finance import describe
from aurora.outbox import Outbox
from aurora.phone_tools import phone_tools
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.store import Store

NOW = datetime(2026, 12, 11, 9, 0)


def make_sched(tmp_path, clock):
    fired = []
    s = Scheduler(Store(str(tmp_path / "a.db")), lambda r, done: fired.append(r), now=lambda: clock[0])
    return s, fired


# ---- fase 2: alarmas en el teléfono

def test_upcoming_expands_repeats_for_the_phone(tmp_path):
    s, _ = make_sched(tmp_path, [NOW])
    s.schedule("agua", NOW + timedelta(hours=1), "daily")
    s.schedule("junta", NOW + timedelta(days=30))
    got = s.upcoming(NOW, days=3)
    assert [(i["text"], i["due"]) for i in got] == [("agua", "2026-12-11T10:00:00"), ("agua", "2026-12-12T10:00:00"), ("agua", "2026-12-13T10:00:00")]


def test_hub_stays_quiet_when_the_phone_already_has_the_alarm(tmp_path):
    clock = [NOW]
    s, fired = make_sched(tmp_path, clock)
    s.schedule("agua", NOW + timedelta(hours=1))
    s.phone_scheduled([(1, "2026-12-11T10:00:00")])
    clock[0] = NOW + timedelta(hours=1)
    s.phone_scheduled([])                # el teléfono vuelve a informar justo después de sonar: no se olvida
    s.tick(clock[0])
    assert fired == [] and s.pending() == []


def test_hub_still_rings_what_the_phone_never_got(tmp_path):
    clock = [NOW]
    s, fired = make_sched(tmp_path, clock)
    s.schedule("agua", NOW + timedelta(hours=1))
    s.phone_scheduled([(1, "2026-12-11T23:00:00")])   # tiene otra hora vieja
    clock[0] = NOW + timedelta(hours=1)
    s.tick(clock[0])
    assert [r.text for r in fired] == ["agua"]


def test_long_poll_returns_as_soon_as_there_is_a_command():
    box = Outbox()
    threading.Timer(0.1, lambda: box.push({"type": "media"})).start()
    t0 = time.monotonic()
    got = box.pop_all(wait=5)
    assert [c["type"] for c in got] == ["media"] and time.monotonic() - t0 < 2
    assert box.pop_all() == []


def test_daily_summary_runs_once_a_day_at_its_time(tmp_path):
    store, sent, clock = Store(str(tmp_path / "a.db")), [], [datetime(2026, 12, 11, 6, 0)]
    d = DailySummary(store, lambda: "buenos días", sent.append, now=lambda: clock[0])
    tool = daily_tools(d)[0].fn
    assert "07:30" in tool(hora="7:30")
    d.tick()
    assert sent == []
    clock[0] = datetime(2026, 12, 11, 7, 31)
    d.tick()
    d.tick()
    assert sent == ["buenos días"]
    clock[0] = datetime(2026, 12, 12, 15, 0)   # PC apagada toda la mañana: ya no tiene caso
    d.tick()
    assert len(sent) == 1
    tool(hora="no")
    clock[0] = datetime(2026, 12, 13, 7, 31)
    d.tick()
    assert len(sent) == 1
    assert "HH:MM" in tool(hora="temprano")


def test_enabling_after_todays_time_starts_tomorrow(tmp_path):
    sent = []
    d = DailySummary(Store(str(tmp_path / "a.db")), lambda: "x", sent.append, now=lambda: NOW)
    daily_tools(d)[0].fn(hora="08:00")
    d.tick()
    assert sent == []


# ---- fase 3: Ábaco

SNAP = {"v": 1, "at": 1797000000000, "totals": {}, "accounts": [{"name": "Nómina", "balance": 5000}],
        "cards": [{"name": "BBVA Oro", "limit": 20000, "owed": 1500}], "categories": ["comida"],
        "accepts": ["gasto", "ingreso", "deshacer", "tarjeta", "pago_tarjeta", "traspaso"]}


def abaco(snap=SNAP):
    outbox, gate, sent = Outbox(), ReplyGate(lambda c, t: None), []
    orig = outbox.push

    def push(cmd, on_delivered=None):
        cid = orig(cmd, on_delivered)
        sent.append(cmd)
        if cmd["type"] == "abaco":
            threading.Timer(0.02, lambda: outbox.report(cid, True, json.dumps(snap))).start()
        return cid

    outbox.push = push
    return {t.name: t.fn for t in phone_tools(outbox, gate, wait=1)}, gate, sent


def test_purchase_with_a_credit_card_is_proposed_on_that_card():
    tools, gate, sent = abaco()
    out = tools["anotar_en_abaco"](tipo="gasto", monto=200, categoria="comida", cuenta="BBVA", descripcion="cena")
    assert "BBVA Oro" in out
    gate.answer("sí")
    assert sent[-1]["type"] == "abaco_add" and sent[-1]["request"]["account"] == "BBVA Oro"


def test_old_abaco_does_not_get_card_operations():
    tools, gate, _ = abaco({**SNAP, "accepts": ["gasto", "ingreso", "deshacer"]})
    assert "actualiza" in tools["pagar_tarjeta_en_abaco"](tarjeta="bbva", monto=100, cuenta="nomina").lower()
    assert gate.pending() is None


def test_paying_a_card_and_moving_money_ask_first():
    tools, gate, sent = abaco({**SNAP, "accounts": [{"name": "Nómina", "balance": 1}, {"name": "Efectivo", "balance": 1}]})
    assert "¿Pago $500.00 a la tarjeta BBVA Oro desde Nómina?" in tools["pagar_tarjeta_en_abaco"](tarjeta="bbva", monto=500, cuenta="nomina")
    gate.answer("sí")
    assert sent[-1]["request"] == {"kind": "pago_tarjeta", "amount": 500.0, "account": "Nómina", "card": "BBVA Oro"}
    assert "¿Paso $100.00 de Nómina a Efectivo?" in tools["traspasar_en_abaco"](monto=100, de="nomina", a="efectivo")
    gate.answer("no")
    assert "misma" in tools["traspasar_en_abaco"](monto=100, de="nomina", a="nomina")


def test_summary_lists_payments_that_are_coming_up():
    snap = {**SNAP, "upcoming": [{"concept": "Pantalla", "card": "BBVA Oro", "amount": 750,
                                  "due": datetime(2026, 12, 14, 12).timestamp() * 1000}]}
    out = describe(snap, NOW)
    assert "Pantalla" in out and "14/12" in out and "$750.00" in out


def test_bank_charge_is_detected_only_for_banks_and_real_charges():
    assert detect_charge("com.bancomer.mbanking", "BBVA", "Compra por $120.50 en OXXO CENTRO con tu tarjeta") == (120.5, "OXXO CENTRO")
    assert detect_charge("com.nu.production", "Nu", "Pagaste $1,200 en Liverpool.") == (1200.0, "Liverpool")
    assert detect_charge("com.whatsapp", "Juan", "compra por $50 en la tienda") is None
    assert detect_charge("com.bancomer.mbanking", "BBVA", "Recibiste un depósito de $500") is None
    assert detect_charge("com.bancomer.mbanking", "BBVA", "Compra rechazada por $500 en X") is None
    assert detect_charge("com.nu.production", "Nu", "Compra hasta $9,000 a meses sin intereses") is None


# ---- fase 4 y rutas nuevas

def client(tmp_path, claude=None, **kw):
    from aurora.agent import Agent
    from aurora.api import create_app
    from aurora.config import Config
    from aurora.inbox import Inbox
    from aurora.tools import build_tools
    from aurora.calendar import FakeCalendar
    from fastapi.testclient import TestClient
    from tests.test_agent import FakeClient
    store, outbox = Store(str(tmp_path / "a.db")), Outbox()
    sched = Scheduler(store, lambda r, done: None)
    gate = ReplyGate(lambda c, t: None)
    agent = Agent(claude or FakeClient(), build_tools(sched, Inbox(Config()), FakeCalendar(), gate), Config())
    kw.setdefault("now", lambda: __import__("datetime").datetime(2026, 12, 15, 12, 0))   # el resumen solo es de día
    app = create_app(agent, Inbox(Config()), gate, outbox, store=store, sched=sched, **kw)
    return TestClient(app), store, sched, outbox


def test_today_and_phone_alarm_routes(tmp_path):
    c, store, sched, _ = client(tmp_path)
    soon = (datetime.now() + timedelta(minutes=30)).replace(microsecond=0)
    sched.schedule("agua", soon)
    store.add_task("chillers")
    today = c.get("/today").json()
    assert today["reminders"] == [{"due": soon.isoformat(), "text": "agua"}] and today["tasks"] == ["chillers"] and today["task_count"] == 1
    item = c.get("/reminders/upcoming").json()["items"][0]
    assert {k: item[k] for k in ("id", "due", "text")} == {"id": 1, "due": soon.isoformat(), "text": "agua"}   # 0.24 trae más campos
    assert c.post("/reminders/scheduled", json={"items": [{"id": 1, "due": soon.isoformat()}]}).json() == {"ok": True}


def test_pending_question_is_flagged_so_the_app_can_show_buttons(tmp_path):
    from tests.test_agent import FakeClient, text, tool
    c, *_ = client(tmp_path, FakeClient(tool("draft_reply", chat="Mamá", text="voy"), text("¿La envío?"), text("hola")))
    assert c.post("/utterance", json={"text": "dile a mamá que voy"}).json()["confirm"] is True
    assert "confirm" not in c.post("/utterance", json={"text": "mejor cuéntame un chiste de gatos"}).json()


def test_new_bank_charge_offers_to_write_it_down_once(tmp_path):
    c, _, _, outbox = client(tmp_path)
    item = {"app": "com.nu.production", "chat": "Nu", "text": "Compra por $80 en Cafe", "key": "k1", "ts": "2026-12-11T09:00:00"}
    c.post("/notifications", json=item)
    c.post("/notifications", json=item)
    said = [x["text"] for x in outbox.pop_all() if x["type"] == "speak"]
    assert len(said) == 1 and "$80.00" in said[0] and "Cafe" in said[0]


def test_a_new_long_poll_releases_the_abandoned_one():
    box, got = Outbox(), {}
    old = threading.Thread(target=lambda: got.update(old=box.pop_all(wait=5)))
    old.start()
    time.sleep(0.1)
    threading.Timer(0.1, lambda: box.push({"type": "media"})).start()
    got["new"] = box.pop_all(wait=5)   # el teléfono cambió de red y volvió a preguntar
    old.join(2)
    assert got["old"] == [] and [c["type"] for c in got["new"]] == ["media"]


def test_unattended_summary_never_leaves_an_action_waiting_for_a_yes(tmp_path):
    from tests.test_agent import FakeClient, text, tool
    c, *_ = client(tmp_path, FakeClient(tool("draft_reply", chat="Mamá", text="voy"), text("Buenos días."), text("ok")))
    assert c.app.state.brief("resumen") == "Buenos días."
    assert "confirm" not in c.post("/utterance", json={"text": "sí"}).json()
    assert c.app.state.brief is not None
