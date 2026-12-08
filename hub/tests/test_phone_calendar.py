import threading
from datetime import datetime

import pytest

from aurora.outbox import Outbox
from aurora.phone_calendar import PhoneCalendar

S, E = datetime(2026, 12, 9, 10, 0), datetime(2026, 12, 9, 11, 0)


def phone_replies(ob, ok, detail, delay=0.05):
    orig = ob.push
    def push(cmd):
        cid = orig(cmd)
        threading.Timer(delay, lambda: ob.report(cid, ok, detail)).start()
        return cid
    ob.push = push


def test_event_command_carries_naive_local_times_and_succeeds():
    ob = Outbox(); phone_replies(ob, True, "ok")
    seen = []
    orig = ob.push
    ob.push = lambda cmd: (seen.append(cmd), orig(cmd))[1]
    PhoneCalendar(ob, timeout=1).add_event("Dentista", S, E)
    assert seen[0] == {"type": "event", "title": "Dentista", "start": "2026-12-09T10:00:00", "end": "2026-12-09T11:00:00"}


def test_phone_failure_is_raised_with_its_reason():
    ob = Outbox(); phone_replies(ob, False, "falta el permiso de calendario")
    with pytest.raises(RuntimeError, match="falta el permiso de calendario"):
        PhoneCalendar(ob, timeout=1).add_event("x", S, E)


def test_no_answer_never_claims_the_event_was_created():
    with pytest.raises(RuntimeError, match="no confirmó"):
        PhoneCalendar(Outbox(), timeout=0.2).add_event("x", S, E)


def test_end_before_start_is_rejected_before_asking_the_phone():
    ob = Outbox()
    with pytest.raises(ValueError):
        PhoneCalendar(ob, timeout=0.2).add_event("x", E, S)
    assert ob.pop_all() == []


def test_stale_event_command_expires_like_replies():
    from tests.test_outbox import Clock
    clk = Clock(); ob = Outbox(clock=clk, reply_ttl=30)
    ob.push({"type": "event", "title": "x", "start": "a", "end": "b"})
    clk.t = 31
    assert ob.pop_all() == []
