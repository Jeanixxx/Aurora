import threading

from aurora.outbox import Outbox
from aurora.phone_tools import phone_tools


def tools(outbox, wait=0.3):
    from aurora.reply_gate import ReplyGate
    return {t.name: t for t in phone_tools(outbox, ReplyGate(lambda c, t: None), wait=wait)}


def answer(outbox, ok, detail=""):
    orig = outbox.push
    def push(cmd):
        cid = orig(cmd)
        threading.Timer(0.05, lambda: outbox.report(cid, ok, detail)).start()
        return cid
    outbox.push = push


def test_navigate_sends_destination_and_confirms_only_when_phone_does():
    o = Outbox()
    answer(o, True)
    out = tools(o)["navigate"].fn(destination="casa de mi mamá")
    assert "abrí" in out.lower()
    assert o.pop_all()[0]["type"] == "navigate"


def test_navigate_reports_failure_and_timeout_honestly():
    o = Outbox()
    answer(o, False, "no hay app de mapas")
    assert "no pude" in tools(o)["navigate"].fn(destination="x").lower()
    assert "no confirmó" in tools(Outbox(), wait=0.05)["navigate"].fn(destination="x").lower()


def test_media_accepts_only_known_actions():
    o = Outbox()
    answer(o, True)
    t = tools(o)["media"]
    assert "listo" in t.fn(action="next").lower()
    assert "no entiendo" in t.fn(action="borrar todo").lower()


def test_call_only_proposes_and_the_gate_places_it_after_a_yes():
    from aurora.reply_gate import ReplyGate
    o = Outbox()
    gate = ReplyGate(lambda c, t: None)
    t = {x.name: x for x in phone_tools(o, gate=gate)}
    out = t["call"].fn(contact="Rosa")
    assert "¿Llamo a Rosa?" in out and "NO" in out        # el modelo ve que aún no se llamó
    assert o.pop_all() == []                               # nada llega al teléfono sin confirmar
    assert gate.answer("sí") == "sent"
    cmd = o.pop_all()[0]
    assert cmd["type"] == "call" and cmd["contact"] == "Rosa" and gate.last_run_id == cmd["id"]


def test_play_music_sends_the_search():
    o = Outbox()
    answer(o, True)
    assert "música" in tools(o)["play_music"].fn(query="algo tranquilo").lower()
    assert o.pop_all()[0] == {"type": "music", "query": "algo tranquilo", "app": "spotify", "id": o.last_id}


def test_a_half_done_action_is_reported_as_such():
    from aurora.outbox import partial
    assert partial("ok") is None and partial("ok|nombre=Rosa") is None
    assert partial("ok, abrí Spotify pero no aceptó la búsqueda; busca «jazz» ahí") == "Abrí Spotify pero no aceptó la búsqueda; busca «jazz» ahí."
    assert partial("ok, abrí el marcador: toca llamar|nombre=Rosa") == "Abrí el marcador: toca llamar."
