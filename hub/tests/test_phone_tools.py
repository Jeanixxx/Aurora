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
