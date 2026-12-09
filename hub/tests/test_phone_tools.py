import threading

from aurora.outbox import Outbox
from aurora.phone_tools import phone_tools


def tools(outbox, wait=0.3):
    return {t.name: t for t in phone_tools(outbox, wait=wait)}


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


def test_call_goes_to_the_phone_and_reports_ambiguity_honestly():
    o = Outbox()
    answer(o, True)
    assert "llamando" in tools(o)["call"].fn(contact="Rosa").lower()
    cmd = o.pop_all()[0]
    assert cmd["type"] == "call" and cmd["contact"] == "Rosa"
    o = Outbox()
    answer(o, False, "hay varios: Rosa López, Rosa Pérez")
    out = tools(o)["call"].fn(contact="Rosa")
    assert "no pude" in out.lower() and "Rosa Pérez" in out


def test_play_music_sends_the_search():
    o = Outbox()
    answer(o, True)
    assert "música" in tools(o)["play_music"].fn(query="algo tranquilo").lower()
    assert o.pop_all()[0] == {"type": "music", "query": "algo tranquilo", "id": o.last_id}
