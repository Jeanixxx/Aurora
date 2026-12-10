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
    assert g.answer("no") != "sent"
    assert g.answer("") != "sent"
    assert sent == [] and g.pending() is None


def test_yes_sends_exact_text():
    sent = []
    g = ReplyGate(lambda c, t: sent.append((c, t)))
    g.draft("Mamá", "Llego tarde, ¡besos!")
    assert g.answer("sí") == "sent"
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


def test_proposed_action_runs_only_after_an_explicit_yes():
    ran = []
    g = ReplyGate(lambda c, t: None)
    assert g.propose("¿Llamo a Rosa?", lambda: ran.append(1) or "id1", ok="Llamando.", fail="No pude llamar") == "¿Llamo a Rosa?"
    assert g.answer("sí por favor") == "sent" and ran == [1] and g.last_run_id == "id1"
    assert (g.last_ok, g.last_fail) == ("Llamando.", "No pude llamar")


def test_proposed_action_is_dropped_on_no_or_other_topic_and_never_runs():
    ran = []
    for answer, kind in [("no", "cancelled"), ("mejor dime la hora", "other"), ("sí pero a otra persona", "other")]:
        g = ReplyGate(lambda c, t: None)
        g.propose("¿Llamo?", lambda: ran.append(1) or "x")
        assert g.answer(answer) == kind
    assert ran == []


def test_proposed_action_expires():
    now = [0.0]
    ran = []
    g = ReplyGate(lambda c, t: None, clock=lambda: now[0], ttl=60)
    g.propose("¿Llamo?", lambda: ran.append(1) or "x")
    now[0] = 61
    assert g.pending() is None and g.answer("sí") == "other" and ran == []


@pytest.mark.parametrize("said", ["Sí así es", "así es", "correcto", "exacto, hazlo", "sí quiero", "por supuesto", "sí, llámala por favor", "va", "órale"])
def test_more_natural_yes_phrases_confirm(said):
    ran = []
    g = ReplyGate(lambda c, t: None)
    g.propose("¿Llamo a mamá?", lambda: ran.append(1) or "id", verb="call")
    assert g.answer(said) == "sent" and ran == [1]


def test_a_short_unclear_reply_asks_again_once_and_keeps_the_draft():
    ran = []
    g = ReplyGate(lambda c, t: None)
    g.propose("¿Llamo a mamá?", lambda: ran.append(1) or "id")
    assert g.answer("café") == "unclear"
    assert g.pending() is not None and g.reprompt() == "¿Llamo a mamá?" and ran == []
    assert g.answer("sí") == "sent" and ran == [1]


def test_a_second_unclear_reply_drops_the_draft():
    g = ReplyGate(lambda c, t: None)
    g.propose("¿Llamo a mamá?", lambda: "id")
    assert g.answer("mmm") == "unclear"
    assert g.answer("eh") == "other" and g.pending() is None


def test_a_real_request_is_not_unclear():
    g = ReplyGate(lambda c, t: None)
    g.propose("¿Llamo a mamá?", lambda: "id")
    assert g.answer("quién es amorcito") == "other" and g.pending() is None
    g.propose("¿Llamo a mamá?", lambda: "id")
    assert g.answer("qué hora es?") == "other"


def test_reprompt_of_a_message_draft_includes_the_text():
    g = ReplyGate(lambda c, t: None)
    g.draft("Mamá", "voy tarde")
    assert g.reprompt() == "Para Mamá: voy tarde. ¿La envío?"


@pytest.mark.parametrize("said,kind", [("ándale", "sent"), ("andale pues", "sent"), ("nel", "cancelled"), ("negativo", "cancelled"), ("nop", "cancelled")])
def test_mexican_yes_and_no(said, kind):
    g = ReplyGate(lambda c, t: None)
    g.draft("x", "y")
    assert g.answer(said) == kind


def test_call_me_her_does_not_send_a_text_draft():
    sent = []
    g = ReplyGate(lambda c, t: sent.append(t))
    g.draft("Rosa", "Llego tarde")
    assert g.answer("llámala") != "sent" and sent == []      # pidió otra cosa: nada se envía


def test_send_it_does_not_place_a_call():
    ran = []
    g = ReplyGate(lambda c, t: None)
    g.propose("¿Llamo a Rosa?", lambda: ran.append(1) or "id", verb="call")
    assert g.answer("mándalo") != "sent" and ran == []


def test_a_doubtful_si_with_question_mark_is_not_a_yes():
    sent = []
    g = ReplyGate(lambda c, t: sent.append(t))
    g.draft("Rosa", "Llego tarde")
    assert g.answer("¿sí?") != "sent" and sent == []


def test_a_second_proposal_in_the_same_turn_is_refused_not_swapped():
    ran = []
    g = ReplyGate(lambda c, t: None)
    g.propose("¿Llamo a Rosa?", lambda: ran.append("rosa") or "id", verb="call")
    with pytest.raises(ValueError):
        g.propose("¿Llamo a Ana?", lambda: ran.append("ana") or "id", verb="call")
    assert g.answer("sí") == "sent" and ran == ["rosa"]
