from datetime import datetime, timedelta
from aurora.store import Store


def test_reminder_survives_reopen(tmp_path):
    p = str(tmp_path / "a.db")
    due = datetime(2026, 12, 8, 8, 0)
    Store(p).add_reminder("llamar a mamá", due)
    got = Store(p).due_reminders(due)
    assert [r.text for r in got] == ["llamar a mamá"]


def test_done_reminder_not_returned(tmp_path):
    s = Store(str(tmp_path / "a.db"))
    due = datetime(2026, 12, 8, 8, 0)
    rid = s.add_reminder("x", due)
    s.mark_done(rid)
    assert s.due_reminders(due + timedelta(hours=1)) == []
