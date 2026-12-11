from datetime import datetime
from aurora.scheduler import Scheduler
from aurora.store import Store

DUE = datetime(2026, 12, 8, 8, 0)


def test_tick_fires_due_once(tmp_path):
    fired = []
    s = Scheduler(Store(str(tmp_path / "a.db")), lambda r, done: (fired.append(r), done()))
    s.schedule("x", DUE)
    assert s.tick(DUE) == 1
    assert s.tick(DUE) == 0
    assert len(fired) == 1


def test_tick_after_restart_fires(tmp_path):
    p = str(tmp_path / "a.db")
    Scheduler(Store(p), lambda r, done: None).schedule("x", DUE)
    fired = []
    assert Scheduler(Store(p), lambda r, done: fired.append(r)).tick(DUE) == 1
    assert fired[0].text == "x"
