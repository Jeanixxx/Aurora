"""Anotar en Ábaco desde Aurora: pregunta lo que falta, propone, y solo anota tras el sí."""
import json
import threading

from aurora.outbox import Outbox
from aurora.phone_tools import phone_tools
from aurora.reply_gate import ReplyGate, say

SNAP = {"v": 1, "accepts": ["gasto", "ingreso", "deshacer"],
        "accounts": [{"name": "Nómina", "balance": 5000}, {"name": "Efectivo", "balance": 300}],
        "categories": ["Comida", "Transporte", "Hogar"]}


class Phone:
    """Teléfono falso: responde la copia de Ábaco y lo que «Ábaco» contestó al anotar."""

    def __init__(self, outbox, snap=SNAP, add=(True, "Anotado en Ábaco. Te quedan $4,950.00 en Nómina.")):
        self.sent, self.snap, self.add = [], snap, add
        orig = outbox.push

        def push(cmd):
            cid = orig(cmd)
            self.sent.append(cmd)
            if cmd["type"] == "abaco":
                res = (True, json.dumps(self.snap)) if isinstance(self.snap, dict) else (False, self.snap)
            elif cmd["type"] in ("abaco_add", "abaco_undo"):
                res = self.add
            else:
                res = (True, "")
            threading.Timer(0.02, lambda: outbox.report(cid, *res)).start()
            return cid
        outbox.push = push

    def writes(self):
        return [c for c in self.sent if c["type"] in ("abaco_add", "abaco_undo")]


def setup(**kw):
    o, g = Outbox(), ReplyGate(lambda c, t: None)
    p = Phone(o, **kw)
    t = {x.name: x for x in phone_tools(o, g, wait=0.5)}
    return o, g, p, t


def confirm(o, g, text="sí"):
    kind = g.answer(text)
    if kind != "sent":
        return kind, None
    ok, detail = o.wait(g.last_run_id, 1.0)
    return kind, say(g.last_ok, detail) if ok else g.last_fail(detail)


def test_missing_account_asks_and_nothing_is_written():
    o, g, p, t = setup()
    out = t["anotar_en_abaco"].fn(tipo="gasto", monto=50, descripcion="Tacos", categoria="comida")
    assert "Falta la cuenta" in out and "Nómina" in out and "Efectivo" in out
    assert g.pending() is None and p.writes() == []


def test_missing_category_for_expense_is_asked():
    o, g, p, t = setup()
    out = t["anotar_en_abaco"].fn(tipo="gasto", monto=50, cuenta="nomina")
    assert "Falta la categoría" in out and "Comida" in out
    assert g.pending() is None


def test_complete_expense_is_proposed_then_written_only_after_yes_and_reports_balance():
    o, g, p, t = setup()
    out = t["anotar_en_abaco"].fn(tipo="gasto", monto=50, descripcion="Tacos", categoria="comida", cuenta="nómina")
    assert "¿Anoto gasto de $50.00 en Comida (Tacos) desde Nómina?" in out
    assert p.writes() == []                       # proponer no escribe
    kind, said = confirm(o, g, "sí, anótalo")
    assert kind == "sent" and "Te quedan $4,950.00" in said
    w = p.writes()
    assert len(w) == 1 and w[0]["request"] == {"kind": "gasto", "amount": 50.0, "description": "Tacos", "category": "Comida", "account": "Nómina"}


def test_no_cancels_and_send_verb_does_not_confirm_a_note():
    o, g, p, t = setup()
    t["anotar_en_abaco"].fn(tipo="gasto", monto=50, descripcion="Tacos", categoria="comida", cuenta="efectivo")
    assert g.answer("envíalo") != "sent"          # otro verbo no confirma (se vuelve a preguntar)
    assert g.answer("no") == "cancelled"
    assert p.writes() == []


def test_income_needs_no_category_and_maps_type():
    o, g, p, t = setup()
    out = t["anotar_en_abaco"].fn(tipo="ingreso", monto=1000, descripcion="Quincena", categoria="salario", cuenta="Nómina")
    assert "¿Anoto ingreso de $1,000.00 (Quincena) a Nómina?" in out
    confirm(o, g)
    assert p.writes()[0]["request"]["category"] == "salario"


def test_unknown_and_ambiguous_accounts_are_asked_never_guessed():
    o, g, p, t = setup(snap={**SNAP, "accounts": [{"name": "BBVA Nómina"}, {"name": "BBVA Ahorro"}, {"name": "Efectivo"}]})
    assert "varias" in t["anotar_en_abaco"].fn(tipo="gasto", monto=5, categoria="comida", cuenta="bbva")
    assert "No hay cuenta «Santander»" in t["anotar_en_abaco"].fn(tipo="gasto", monto=5, categoria="comida", cuenta="Santander")
    assert "BBVA Nómina" in t["anotar_en_abaco"].fn(tipo="gasto", monto=5, categoria="comida", cuenta="bbva nom")
    assert g.pending() is not None


def test_bad_amounts_and_old_abaco_and_sharing_off():
    o, g, p, t = setup()
    assert "monto" in t["anotar_en_abaco"].fn(tipo="gasto", monto=0, cuenta="Nómina")
    assert "monto" in t["anotar_en_abaco"].fn(tipo="gasto", monto=50_000_000, cuenta="Nómina")
    assert "gastos o ingresos" in t["anotar_en_abaco"].fn(tipo="transferencia", monto=5)
    old = {k: v for k, v in SNAP.items() if k != "accepts"}
    assert "actualiza Ábaco" in setup(snap=old)[3]["anotar_en_abaco"].fn(tipo="gasto", monto=5, categoria="comida", cuenta="Nómina")
    assert "Compartir con Aurora" in setup(snap="apagada")[3]["anotar_en_abaco"].fn(tipo="gasto", monto=5)


def test_abaco_refusal_is_said_honestly():
    o, g, p, t = setup(add=(False, "Falta la cuenta. Opciones: Nómina."))
    t["anotar_en_abaco"].fn(tipo="gasto", monto=50, categoria="comida", cuenta="Nómina")
    kind, said = confirm(o, g)
    assert said == "No lo anoté en Ábaco: Falta la cuenta. Opciones: Nómina."


def test_undo_names_what_was_added_and_needs_yes():
    o, g, p, t = setup()
    t["anotar_en_abaco"].fn(tipo="gasto", monto=50, descripcion="Tacos", categoria="comida", cuenta="Nómina")
    confirm(o, g, "sí")
    p.add = (True, "Listo, lo quité de Ábaco.")
    out = t["deshacer_abaco"].fn()
    assert "¿Quito de Ábaco el gasto de $50.00 (Tacos)?" in out
    assert confirm(o, g, "sí, quítalo") == ("sent", "Listo, lo quité de Ábaco.")
    assert p.writes()[-1] == {"type": "abaco_undo"}
    assert "¿Quito de Ábaco lo último que anoté por ti?" in t["deshacer_abaco"].fn()


def test_api_end_to_end_waits_longer_and_says_abacos_balance(tmp_path):
    """Por el api real: el sí espera el acuse (más tiempo que lo normal) y dice lo que Ábaco respondió."""
    from fastapi.testclient import TestClient
    from aurora.agent import Agent
    from aurora.api import create_app
    from aurora.config import Config
    from aurora.inbox import Inbox
    from tests.test_agent import FakeClient, text, tool

    client = FakeClient(tool("anotar_en_abaco", tipo="gasto", monto=50, descripcion="Tacos", categoria="comida", cuenta="Nómina"),
                        text("¿Anoto gasto de $50.00 en Comida (Tacos) desde Nómina?"))
    cfg, o = Config(), Outbox()
    g = ReplyGate(lambda c, t: None)
    p = Phone(o)
    slow = p.add
    orig_push = o.push

    def push(cmd):   # Ábaco cerrada: tarda más que result_timeout en confirmar
        if cmd["type"] == "abaco_add":
            cid = super_push(cmd)
            threading.Timer(0.3, lambda: o.report(cid, *slow)).start()
            return cid
        return orig_push(cmd)
    super_push = Outbox.push.__get__(o)
    o.push = push
    c = TestClient(create_app(Agent(client, phone_tools(o, g, wait=0.5), cfg), Inbox(cfg), g, o, result_timeout=0.1))
    first = c.post("/utterance", json={"text": "gasté 50 en tacos de nómina"}).json()
    assert first["awaiting"] is True
    second = c.post("/utterance", json={"text": "sí"}).json()
    assert second["reply"] == "Anotado en Ábaco. Te quedan $4,950.00 en Nómina."
