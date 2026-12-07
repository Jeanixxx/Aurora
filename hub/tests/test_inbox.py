from datetime import datetime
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
