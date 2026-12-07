from datetime import datetime
import pytest
from aurora.calendar import FakeCalendar

S = datetime(2026, 12, 9, 10, 0)


def test_fake_calendar_records_event():
    c = FakeCalendar()
    c.add_event("Dentista", S, datetime(2026, 12, 9, 11, 0))
    assert c.events[0][0] == "Dentista"


def test_end_before_start_rejected():
    with pytest.raises(ValueError):
        FakeCalendar().add_event("x", S, datetime(2026, 12, 9, 9, 0))
