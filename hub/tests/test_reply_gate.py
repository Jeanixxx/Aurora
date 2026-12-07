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
