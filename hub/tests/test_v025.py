"""0.25: lo que salió de auditar el hub corriéndolo (sincronización, órdenes, puerta, base de datos)."""
import sqlite3
import threading
import time
from datetime import datetime, timedelta

import pytest

from aurora.inbox import Inbox, Notification
from aurora.config import Config
from aurora.outbox import Outbox
from aurora.store import Store
from aurora.sync import PER_CALL, Sync
from aurora.scheduler import Scheduler
from tests.test_phases import client
from tests.test_sync import op
from tests.test_windows import gated_client


# ---- /sync: todo o nada, fila larga, cambio que truena

def test_a_batch_cut_in_half_leaves_nothing_and_the_resend_does_not_duplicate(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    sched = Scheduler(store, lambda r, done: None)
    real = store.add_task
    calls = []

    def dies_on_the_third(*a, **k):   # como si el hub se apagara a media fila
        calls.append(1)
        if len(calls) == 3:
            raise KeyboardInterrupt
        return real(*a, **k)

    store.add_task = dies_on_the_third
    ops = [op(i, "task", "add", id=-i, text=f"p{i}") for i in range(1, 6)]
    with pytest.raises(KeyboardInterrupt):
        Sync(store, sched).apply(ops, "tel", datetime.now())
    store.add_task = real
    assert store.tasks() == []   # nada a medias
    Sync(store, sched).apply(ops, "tel", datetime.now())
    Sync(store, sched).apply(ops, "tel", datetime.now())   # el teléfono reenvía otra vez
    assert [t for _, t in store.tasks()] == ["p1", "p2", "p3", "p4", "p5"]


def test_the_saved_batch_survives_reopening_the_base(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    Sync(store, Scheduler(store, lambda r, d: None)).apply([op(1, "note", "add", id=-1, text="idea")], "tel", datetime.now())
    again = Store(str(tmp_path / "a.db"))
    assert again.note_items()[0]["text"] == "idea" and "tel:1" in again.setting("sync_done")


def test_one_change_that_breaks_does_not_block_the_queue(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    sched = Scheduler(store, lambda r, done: None)
    real = store.add_note
    store.add_note = lambda *a, **k: (_ for _ in ()).throw(RuntimeError("raro"))
    out = Sync(store, sched).apply([op(1, "note", "add", id=-1, text="x"), op(2, "task", "add", id=-2, text="sí")], "tel", datetime.now())
    store.add_note = real
    assert [r["ok"] for r in out["results"]] == [False, True] and out["results"][0]["why"] == "error"
    assert [t for _, t in store.tasks()] == ["sí"]


def test_a_long_offline_queue_goes_through_in_parts(tmp_path):
    c, store, *_ = client(tmp_path)
    ops = [op(i, "note", "add", id=-i, text=f"n{i}") for i in range(1, 1202)]
    first = c.post("/sync", json={"device": "tel", "ops": ops})
    assert first.status_code == 200 and len(first.json()["results"]) == PER_CALL   # antes: 422 para siempre
    answered = {r["seq"] for r in first.json()["results"]}
    rest = [o for o in ops if o["seq"] not in answered]
    while rest:
        out = c.post("/sync", json={"device": "tel", "ops": rest}).json()
        answered = {r["seq"] for r in out["results"]}
        rest = [o for o in rest if o["seq"] not in answered]
    assert len(store.note_items(limit=5000)) == 1201


def test_sync_accepts_a_queue_bigger_than_two_megabytes(tmp_path):
    c, store, *_ = client(tmp_path)
    ops = [op(i, "note", "add", id=-i, text="x" * 3900) for i in range(1, 700)]
    assert c.post("/sync", json={"device": "tel", "ops": ops}).status_code == 200


# ---- la puerta: contraseña antes que cuerpo, tamaño aunque no lo declare

def test_a_chunked_body_without_size_is_cut_off(tmp_path):
    c, *_ = gated_client(tmp_path, token="t")
    chunks = (b"x" * (1 << 20) for _ in range(5))
    r = c.post("/notifications", content=chunks, headers={"content-type": "application/json", "authorization": "Bearer t"})
    assert r.status_code == 413


def test_without_the_password_the_body_is_never_read(tmp_path):
    c, *_ = gated_client(tmp_path, token="t")
    read = []

    def body():
        read.append(1)
        yield b"{}"

    assert c.post("/notifications", content=body(), headers={"content-type": "application/json"}).status_code == 401
    assert read == []


def test_normal_requests_still_pass_the_gate(tmp_path):
    c, *_ = gated_client(tmp_path, token="t")
    h = {"authorization": "Bearer t"}
    assert c.get("/ping", headers=h).json() == {"ok": True}
    n = {"app": "a", "chat": "x", "text": "hola", "key": "k", "ts": "2026-12-11T09:00:00"}
    assert c.post("/notifications", json=n, headers=h).status_code == 200


# ---- órdenes con acuse: lo que se perdió en el camino se vuelve a mandar

def test_without_ack_an_order_taken_by_a_dead_wait_is_lost_as_before():
    box = Outbox()
    box.push({"type": "speak", "text": "hola"})
    assert len(box.pop_all()) == 1 and box.pop_all() == []   # la app vieja: igual que antes


def test_with_ack_an_order_that_never_arrived_is_sent_again():
    box, delivered = Outbox(), []
    cid = box.push({"type": "speak", "text": "Señor, le escribió Mamá."}, on_delivered=lambda: delivered.append(1))
    assert [c["id"] for c in box.pop_all(ack=[])] == [cid]   # la toma una espera que ya nadie escucha
    assert delivered == []                                    # aún no se da por entregada
    again = box.pop_all(ack=[])                               # el teléfono vuelve sin haberla recibido
    assert [c["id"] for c in again] == [cid]
    assert box.pop_all(ack=[cid]) == [] and delivered == [1]  # ahora sí llegó


def test_a_waiting_poll_with_ack_returns_the_lost_order_at_once():
    box = Outbox()
    cid = box.push({"type": "speak", "text": "x"})
    box.pop_all(ack=[])
    t = time.monotonic()
    assert [c["id"] for c in box.pop_all(wait=5, ack=[])] == [cid] and time.monotonic() - t < 1


def test_an_unconfirmed_action_is_not_resent_after_the_user_was_told_so():
    now = [0.0]
    box = Outbox(clock=lambda: now[0])
    cid = box.push({"type": "call", "contact": "Ana"})
    box.pop_all(ack=[])
    assert box.wait(cid, timeout=0.01) is None   # «no confirmó»
    assert box.pop_all(ack=[]) == []


def test_an_old_reply_is_not_resent_after_its_time():
    now = [0.0]
    box = Outbox(clock=lambda: now[0])
    box.push({"type": "reply", "chat": "Ana", "text": "ok"})
    box.pop_all(ack=[])
    now[0] = 31.0
    assert box.pop_all(ack=[]) == []


def test_commands_route_takes_ack(tmp_path):
    c, _, _, outbox = gated_client(tmp_path)
    cid = outbox.push({"type": "speak", "text": "x"})
    assert [o["id"] for o in c.get("/commands?ack=").json()] == [cid]
    assert [o["id"] for o in c.get("/commands?ack=").json()] == [cid]   # no llegó: otra vez
    assert c.get(f"/commands?ack={cid}").json() == []


# ---- lo que se hace en la pantalla mientras Aurora contesta no se anima como suyo

def test_screen_changes_during_a_turn_are_not_in_its_ops(tmp_path):
    from tests.test_agent import FakeClient, text
    slow = FakeClient(text("Listo."))
    real = slow.messages.create

    def create(**kw):
        time.sleep(0.3)
        return real(**kw)

    slow.messages.create = create
    c, store, *_ = gated_client(tmp_path, slow)
    out = {}
    th = threading.Thread(target=lambda: out.update(c.post("/utterance", json={"text": "hola"}).json()))
    th.start()
    time.sleep(0.1)
    c.post("/tasks", json={"text": "desde la pantalla"})
    th.join()
    assert "ui" not in out


# ---- base de datos

def test_the_base_uses_wal_and_indexes(tmp_path):
    Store(str(tmp_path / "a.db"))
    db = sqlite3.connect(tmp_path / "a.db")
    assert db.execute("PRAGMA journal_mode").fetchone()[0] == "wal"
    names = {r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type = 'index'")}
    assert {"idx_reminders_done_due", "idx_archive_ts"} <= names


def test_the_archive_keeps_its_cap_without_sorting_on_every_notice(tmp_path):
    store, now = Store(str(tmp_path / "a.db")), datetime.now()
    for i in range(130):
        store.archive_notification(Notification("a", "x", "t", f"k{i}", now - timedelta(minutes=130 - i)), now, cap=60)
    left = store._db.execute("SELECT COUNT(*) FROM notif_archive").fetchone()[0]
    assert 60 <= left < 110 and store.search_archive("", limit=1)[0][3] == now - timedelta(minutes=1)


def test_quick_check_says_ok_on_a_healthy_base(tmp_path):
    assert Store(str(tmp_path / "a.db")).quick_check() == "ok"


def test_notes_without_search_only_read_what_is_shown(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    for i in range(10):
        store.add_note(f"n{i}")
    assert store.notes(limit=3) == [s for s in store.notes(limit=30)][-3:]
    assert len(store.notes(limit=3, find="n")) == 3


def test_a_full_bar_is_not_rewritten_every_minute(tmp_path):
    store = Store(str(tmp_path / "a.db"))
    now = datetime(2026, 12, 20, 9)
    inbox = Inbox(Config(), store, now=lambda: now)
    bar = [Notification("a", f"c{i}", "t", f"k{i}", now - timedelta(seconds=i)) for i in range(300)]   # lo más que manda la app
    inbox.sync(bar)
    writes = []
    store.save_notification = lambda n: writes.append(n)
    inbox.sync(bar)
    assert writes == []   # antes: tope de 200 < 300, se borraban 100 y se volvían a escribir cada minuto


def test_the_fixed_instructions_are_cached_and_each_call_is_logged(tmp_path, caplog):
    import logging
    from types import SimpleNamespace as NS
    from aurora.agent import Agent
    from tests.prompt_text import system_text
    from tests.test_agent import FakeClient
    reply = NS(stop_reason="end_turn", content=[NS(type="text", text="Hola.")],
               usage=NS(input_tokens=40, cache_read_input_tokens=6200, cache_creation_input_tokens=0, output_tokens=5))
    claude = FakeClient(reply, reply)
    agent = Agent(claude, [], Config())
    with caplog.at_level(logging.INFO, logger="aurora"):
        agent.handle("hola")
        agent.handle("otra", voice=True)
    first, second = claude.calls[0]["system"], claude.calls[1]["system"]
    assert first[0]["cache_control"] == {"type": "ephemeral"} and first[0]["text"] == second[0]["text"]   # lo fijo no cambia
    assert "voz alta" in system_text(claude.calls[1]).lower() and "+6200 de caché" in caplog.text
