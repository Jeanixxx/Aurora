from aurora.config import Config


def test_default_model_is_haiku():
    assert Config().model == "claude-haiku-5-5"
