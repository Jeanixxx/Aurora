from aurora.outbox import Outbox


class Clock:
    def __init__(self): self.t = 0.0
    def __call__(self): return self.t


def test_last_reply_id_ignores_other_commands():
    ob = Outbox()
    rid = ob.push({"type": "reply", "chat": "a", "text": "b"})
    ob.push({"type": "speak", "text": "Recordatorio: agua"})
    assert ob.last_reply_id == rid


def test_stale_reply_is_never_delivered_late():
    clk = Clock()
    ob = Outbox(clock=clk, reply_ttl=30)
    ob.push({"type": "reply", "chat": "a", "text": "b"})
    clk.t = 31
    assert ob.pop_all() == []


def test_reminder_commands_survive_while_phone_is_offline():
    clk = Clock()
    ob = Outbox(clock=clk, reply_ttl=30)
    ob.push({"type": "speak", "text": "Recordatorio: agua"})
    clk.t = 3600
    assert [c["type"] for c in ob.pop_all()] == ["speak"]


def test_old_commands_and_acks_are_pruned_so_memory_does_not_grow_forever():
    clock = Clock()
    ob = Outbox(clock=clock)
    for _ in range(50):
        ob.push({"type": "speak", "text": "x"})
    clock.t = 4000                       # más de una hora después
    ob.push({"type": "speak", "text": "nuevo"})
    assert len(ob._events) == 1


def test_stale_actions_like_calls_are_never_delivered_late():
    clk = Clock()
    ob = Outbox(clock=clk, reply_ttl=30)
    for t in ("call", "music", "navigate", "open_app", "media", "abaco"):
        ob.push({"type": t})
    clk.t = 31
    assert ob.pop_all() == []


def test_a_command_nobody_waits_for_anymore_is_withdrawn():
    ob = Outbox()
    cid = ob.push({"type": "call", "contact": "Mamá"})
    assert ob.wait(cid, 0.01) is None      # el hub ya dijo «no confirmó»
    assert ob.pop_all() == []              # así que el teléfono nunca llamará tarde


def test_a_command_already_collected_is_not_affected_by_withdrawal():
    ob = Outbox()
    cid = ob.push({"type": "call", "contact": "Mamá"})
    assert len(ob.pop_all()) == 1
    ob.report(cid, True, "ok")
    assert ob.wait(cid, 0.01) == (True, "ok")
