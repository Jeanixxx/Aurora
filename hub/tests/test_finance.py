import json
from datetime import datetime

from aurora.finance import describe
from aurora.outbox import Outbox
from aurora.phone_tools import phone_tools
from aurora.reply_gate import ReplyGate

NOW = datetime(2026, 12, 10, 15, 0)


def ms(y, m, d, h=12):
    return int(datetime(y, m, d, h).timestamp() * 1000)


SNAP = {
    "v": 1, "at": ms(2026, 12, 10, 14),
    "totals": {"available": 1500.5, "assets": 2000, "debt": 300, "netWorth": 1700},
    "accounts": [{"name": "Nómina", "type": "débito", "balance": 1500.5}],
    "cards": [{"name": "Visa", "limit": 5000, "owed": 300}],
    "budgets": [{"category": "comida", "amount": 2000, "spent": 800, "remaining": 1200}],
    "loans": [{"name": "Préstamo coche", "owed": 8000, "payment": 900}],
    "owedToMe": [{"person": "Juan", "concept": "comida", "amount": 150}],
    "movements": [
        {"at": ms(2026, 12, 10, 9), "type": "gasto", "description": "Tacos", "amount": 85, "direction": "out", "category": "comida", "account": "Nómina"},
        {"at": ms(2026, 12, 5), "type": "ingreso", "description": "Quincena", "amount": 8000, "direction": "in", "category": "nómina", "account": "Nómina"},
        {"at": ms(2026, 12, 3), "type": "gasto", "description": "Uber", "amount": 120, "direction": "out", "category": "transporte", "account": "Nómina"},
        {"at": ms(2026, 11, 20), "type": "gasto", "description": "Súper", "amount": 900, "direction": "out", "category": "comida", "account": "Nómina"},
    ],
}


def test_month_summary_totals_and_categories():
    t = describe(SNAP, NOW, periodo="mes")
    assert "ingresos $8,000.00" in t and "gastos $205.00" in t
    assert "comida $85.00" in t and "transporte $120.00" in t
    assert "Súper" not in t                      # es de noviembre


def test_today_and_week_filters():
    assert "gastos $85.00" in describe(SNAP, NOW, periodo="hoy")
    assert "Uber" not in describe(SNAP, NOW, periodo="hoy")
    week = describe(SNAP, NOW, periodo="semana")
    assert "Tacos" in week and "Quincena" in week and "Uber" not in week   # 7 días: del 3 sí/no según la hora; el 3 queda fuera


def test_all_period_includes_older_months():
    assert "Súper" in describe(SNAP, NOW, periodo="todo")


def test_category_and_text_filters():
    t = describe(SNAP, NOW, periodo="todo", categoria="comida")
    assert "Tacos" in t and "Súper" in t and "Uber" not in t
    assert "gastos $985.00" in t
    assert "Uber" in describe(SNAP, NOW, periodo="todo", buscar="uber")


def test_balances_debts_and_budgets_are_listed():
    t = describe(SNAP, NOW)
    for piece in ("Nómina $1,500.50", "Visa", "$300.00", "Préstamo coche", "Juan", "comida: gastado $800.00 de $2,000.00"):
        assert piece in t


def test_old_copy_is_flagged():
    old = {**SNAP, "at": ms(2026, 12, 7)}
    assert "desactualizada" in describe(old, NOW)
    assert "desactualizada" not in describe(SNAP, NOW)


def test_malformed_snapshot_does_not_crash():
    assert "No pude leer" in describe({"v": 99}, NOW)
    assert "No pude leer" in describe({}, NOW)


def test_empty_movements_say_so():
    t = describe({**SNAP, "movements": []}, NOW, periodo="mes")
    assert "Sin movimientos" in t


def tools(outbox, report):
    import threading
    orig = outbox.push
    def push(cmd):
        cid = orig(cmd)
        threading.Timer(0.02, lambda: outbox.report(cid, *report)).start()
        return cid
    outbox.push = push
    return {t.name: t for t in phone_tools(outbox, ReplyGate(lambda c, t: None), wait=1.0, now=lambda: NOW)}


def test_tool_reads_the_phone_copy():
    ob = Outbox()
    t = tools(ob, (True, json.dumps(SNAP)))["consultar_abaco"]
    out = t.fn(periodo="mes")
    assert "gastos $205.00" in out
    assert ob.pop_all()[0]["type"] == "abaco"


def test_tool_explains_each_failure():
    for detail, word in (("no_instalada", "no está instalada"), ("apagada", "Compartir con Aurora"), ("vacia", "abre Ábaco")):
        out = tools(Outbox(), (False, detail))["consultar_abaco"].fn()
        assert word in out


def test_tool_without_phone_answer_does_not_invent():
    ob = Outbox()
    out = {t.name: t for t in phone_tools(ob, ReplyGate(lambda c, t: None), wait=0.05, now=lambda: NOW)}["consultar_abaco"].fn()
    assert "no confirmó" in out


def test_odd_movements_never_break_or_mislead_the_summary():
    snap = {**SNAP, "movements": [
        {"at": ms(2026, 12, 3) // 1000, "description": "Uber", "amount": -120, "direction": "out", "account": "Nómina"},  # segundos, negativo, sin categoría
        {"at": None, "description": "roto", "amount": 5, "direction": "out"},                                              # se salta
        {"at": ms(2026, 12, 9), "type": "gasto", "description": "Café", "amount": "40", "direction": "out", "category": "comida"},
    ]}
    t = describe(snap, NOW, periodo="mes")
    assert "gastos $160.00" in t and "$-" not in t
    assert t.index("Café") < t.index("Uber")          # el más reciente primero aunque llegue en otro orden
    assert "roto" not in t
