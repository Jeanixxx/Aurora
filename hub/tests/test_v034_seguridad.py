"""0.34, seguridad: un «sí» de verdad, texto ajeno en la conversación, códigos de verificación, «olvida todo» y empaquetado."""
import pytest

from aurora.reply_gate import ReplyGate

# ---------------------------------------------------------------- 1. un «sí» de verdad

PREGUNTAS = [("¿Borro el pendiente «llevar la caja»?", "undo"), ("¿Anoto gasto de $500.00 en Comida desde Nómina?", "note"),
             ("¿Paso el pedido 12 a listo?", ""), ("¿Llamo a Rosa?", "call")]
# frases normales que empiezan como un «sí» y hablan de otra cosa
OTRA_COSA = ["va a llover mañana", "va al taller", "va la vida", "vale la pena", "vale cincuenta pesos", "sale el camión", "sale el camión a las 5",
             "sale caro", "quiero ver el pedido", "procede de Puebla", "correcto el dato era otro", "claro amor", "claro mi vida", "claro está lloviendo",
             "sí llueve no salgo", "si llueve mañana me quedo", "si vas al súper trae leche", "si quieres", "sí mañana", "sí pero mañana",
             "dale de comer al perro", "ok google", "adelante de la casa hay un carro", "qué va", "que va", "está lloviendo", "sí, son 700 pesos"]


def puerta(pregunta: str, verbo: str):
    hechas = []
    g = ReplyGate(lambda c, t: hechas.append(t))
    if verbo == "send":
        g.draft("Rosa", "Llego tarde")
    else:
        g.propose(pregunta, lambda: hechas.append(pregunta) or "id", verb=verbo)
    return g, hechas


@pytest.mark.parametrize("dicho", OTRA_COSA)
@pytest.mark.parametrize("pregunta,verbo", [*PREGUNTAS, ("", "send")])
def test_hablar_de_otra_cosa_no_confirma_nada(pregunta, verbo, dicho):
    g, hechas = puerta(pregunta, verbo)
    assert g.answer(dicho) != "sent" and hechas == []


@pytest.mark.parametrize("dicho", ["sí", "sí, mándalo", "dale", "va", "sale", "órale", "claro que sí", "sí por favor", "sale pues", "va, mándalo", "vale"])
def test_un_si_claro_manda_el_mensaje(dicho):
    g, hechas = puerta("", "send")
    assert g.answer(dicho) == "sent" and hechas == ["Llego tarde"]


@pytest.mark.parametrize("dicho", ["sí amor", "sí mi amor", "dale", "dale, gordo", "va", "va mi amor", "claro que sí, amor", "sí son 500 pesos", "sí, 500", "sí, en comida",
                                   "sí, de nómina", "ok, anótalo", "claro"])
def test_un_si_con_carino_o_repitiendo_la_pregunta_anota(dicho):
    g, hechas = puerta(*PREGUNTAS[1])
    assert g.answer(dicho) == "sent" and len(hechas) == 1


def test_un_si_que_sigue_con_otra_cosa_vuelve_a_preguntar_una_sola_vez():
    g, hechas = puerta(*PREGUNTAS[0])
    assert g.answer("si llueve mañana me quedo") == "unclear" and g.pending() is not None
    assert g.answer("si llueve mañana me quedo") == "other" and g.pending() is None and hechas == []


def test_que_va_es_un_no():
    g, hechas = puerta(*PREGUNTAS[0])
    assert g.answer("¡Qué va!") == "cancelled" and hechas == []
