from aurora.home import NullHome


def test_null_home_reports_no_devices():
    assert "sin dispositivos" in NullHome().set_state("luz cuarto", "on")
