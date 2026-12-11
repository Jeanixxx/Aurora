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


def test_memories_persist_forget_and_dedupe(tmp_path):
    p = str(tmp_path / "a.db")
    s = Store(p)
    s.add_memory("Mi mamá se llama Rosa")
    s.add_memory("mi mamá se llama rosa")           # repetido: no se guarda dos veces
    s.add_memory("Prefiere reuniones por la tarde")
    assert Store(p).memories() == ["Mi mamá se llama Rosa", "Prefiere reuniones por la tarde"]
    assert s.forget_memory("reuniones") == 1
    assert s.memories() == ["Mi mamá se llama Rosa"]


def test_pending_reminders_lists_only_future_undone(tmp_path):
    s = Store(str(tmp_path / "a.db"))
    a = s.add_reminder("a", datetime(2026, 12, 9, 8, 0))
    s.add_reminder("b", datetime(2026, 12, 9, 9, 0))
    s.mark_done(a)
    assert [r.text for r in s.pending_reminders()] == ["b"]


def test_notes_persist_newest_last_and_are_limited(tmp_path):
    p = str(tmp_path / "a.db")
    s = Store(p)
    for t in ["idea uno", "idea dos", "idea tres"]:
        s.add_note(t, datetime(2026, 12, 11, 9))
    assert Store(p).notes(limit=2) == ["11/12/2026: idea dos", "11/12/2026: idea tres"]


def test_store_is_safe_with_the_scheduler_thread_and_requests_writing_at_once(tmp_path):
    import threading
    s = Store(str(tmp_path / "a.db"))
    def work(n):
        for i in range(60):
            s.add_reminder(f"r{n}-{i}", datetime(2026, 12, 9, 8, 0))
            s.add_memory(f"m{n}-{i}")
            s.due_reminders(datetime(2030, 1, 1))
    ts = [threading.Thread(target=work, args=(n,)) for n in range(6)]
    [t.start() for t in ts]; [t.join() for t in ts]
    assert len(s.pending_reminders()) == 360 and len(s.memories()) == 360
