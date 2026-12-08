from aurora.reply_gate import ReplyGate


def test_no_send_without_confirm():
    sent = []
    g = ReplyGate(lambda c, t: sent.append((c, t)))
    g.draft("Mamá", "Llego tarde")
    assert sent == []


def test_no_answer_never_sends():
    sent = []
    g = ReplyGate(lambda c, t: sent.append((c, t)))
    g.draft("Mamá", "Llego tarde")
    assert g.confirm("no") is False
    assert g.confirm("") is False
    assert sent == [] and g.pending() is None


def test_yes_sends_exact_text():
    sent = []
    g = ReplyGate(lambda c, t: sent.append((c, t)))
    g.draft("Mamá", "Llego tarde, ¡besos!")
    assert g.confirm("sí") is True
    assert sent == [("Mamá", "Llego tarde, ¡besos!")]


import pytest


@pytest.mark.parametrize("said", ["Sí, envíalo", "sí por favor", "Claro, mándalo.", "dale", "ok, adelante"])
def test_dictated_confirmations_are_accepted(said):
    sent = []
    g = ReplyGate(lambda c, t: sent.append((c, t)))
    g.draft("Mamá", "x")
    assert g.answer(said) == "sent" and sent == [("Mamá", "x")]


@pytest.mark.parametrize("said", ["sí pero cámbialo", "sí no", "no", "cancela", "mejor no", "espera"])
def test_ambiguous_or_negative_never_sends(said):
    sent = []
    g = ReplyGate(lambda c, t: sent.append((c, t)))
    g.draft("Mamá", "x")
    assert g.answer(said) != "sent" and sent == []


def test_answer_distinguishes_cancel_from_other_topic():
    g = ReplyGate(lambda c, t: None)
    g.draft("a", "b")
    assert g.answer("cancela") == "cancelled"
    g.draft("a", "b")
    assert g.answer("qué notificaciones tengo") == "other"
    assert g.pending() is None


def test_pending_draft_expires():
    now = [0.0]
    g = ReplyGate(lambda c, t: None, clock=lambda: now[0], ttl=300)
    g.draft("a", "b")
    now[0] = 301
    assert g.pending() is None
