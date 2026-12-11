from datetime import datetime, timedelta
from aurora.config import Config
from aurora.inbox import Inbox, Notification

TS = datetime(2026, 12, 8, 8, 0)


def n(app="wa", chat="Mamá", text="hola", key="1"):
    return Notification(app=app, chat=chat, text=text, key=key, ts=TS)


def test_excluded_app_dropped():
    i = Inbox(Config(excluded_apps={"bank"}))
    assert i.ingest(n(app="bank")) is False
    assert i.unread() == []


def test_excluded_chat_dropped():
    i = Inbox(Config(excluded_chats={"Secreto"}))
    assert i.ingest(n(chat="Secreto")) is False
    assert i.unread() == []


def test_hidden_text_kept_with_text_none():
    i = Inbox(Config())
    assert i.ingest(n(text=None)) is True
    assert i.unread()[0].text is None


def test_same_notification_key_is_updated_not_duplicated():
    i = Inbox(Config())
    i.ingest(n(text="hola", key="k"))
    i.ingest(n(text="hola, ¿estás?", key="k"))
    assert [x.text for x in i.unread()] == ["hola, ¿estás?"]


def test_inbox_keeps_only_the_latest_ones():
    from aurora.inbox import KEEP
    i = Inbox(Config(), now=lambda: TS)
    for k in range(KEEP + 30):
        i.ingest(Notification("wa", "x", f"m{k}", str(k), TS + timedelta(seconds=k)))
    got = i.unread()
    assert len(got) == KEEP and got[-1].text == f"m{KEEP + 29}"


# ---------- 0.16: lo mismo que ves en tu barra

from aurora.store import Store

NOW = datetime(2026, 12, 8, 20, 0)


def at(h, key, text="hola", chat="Mamá"):
    return Notification(app="wa", chat=chat, text=text, key=key, ts=datetime(2026, 12, 8, h, 0))


def test_sync_recovers_notifications_that_never_arrived():
    i = Inbox(Config(), now=lambda: NOW)
    i.sync([at(9, "a"), at(10, "b", chat="Rosa")])           # ya estaban en la barra al conectar
    assert [x.key for x in i.unread()] == ["a", "b"]


def test_what_left_the_bar_becomes_seen_not_pending():
    i = Inbox(Config(), now=lambda: NOW)
    i.ingest(at(9, "a")); i.ingest(at(10, "b"))
    i.sync([at(10, "b")])                                    # «a» ya no está: la abriste
    assert [x.key for x in i.unread()] == ["b"]
    assert [x.key for x in i.seen_today()] == ["a"]
    assert i.mark_seen("b") is True and i.unread() == []


def test_a_seen_message_that_comes_back_is_pending_again():
    i = Inbox(Config(), now=lambda: NOW)
    i.ingest(at(9, "a")); i.mark_seen("a")
    i.ingest(at(11, "a", text="otro mensaje"))
    assert [x.text for x in i.unread()] == ["otro mensaje"]


def test_seen_from_other_days_is_forgotten_but_pending_stays():
    i = Inbox(Config(), now=lambda: datetime(2026, 12, 9, 8, 0))
    old_seen = Notification("wa", "A", "x", "s", datetime(2026, 12, 8, 9), seen=True)
    i.sync([Notification("wa", "B", "sigue en la barra", "p", datetime(2026, 12, 8, 23))])
    i._items["s"] = old_seen; i._prune()
    assert "s" not in i._items and [x.key for x in i.unread()] == ["p"]


def test_a_hub_restart_remembers_everything(tmp_path):
    store = Store(str(tmp_path / "n.db"))
    i = Inbox(Config(), store=store, now=lambda: NOW)
    i.ingest(at(9, "a")); i.ingest(at(10, "b")); i.mark_seen("a")
    again = Inbox(Config(), store=Store(str(tmp_path / "n.db")), now=lambda: NOW)
    assert [x.key for x in again.unread()] == ["b"] and [x.key for x in again.seen_today()] == ["a"]


def test_excluded_chats_are_ignored_by_sync_too():
    i = Inbox(Config(excluded_chats={"Secreto"}), now=lambda: NOW)
    i.sync([at(9, "a", chat="Secreto")])
    assert i.unread() == []
