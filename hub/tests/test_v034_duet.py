"""0.34: el canal con Duet se revisa solo, avisa a buena hora y entiende «Duet» aunque el teléfono oiga «Edward»."""
import threading
from datetime import datetime, timedelta

import pytest

from aurora.guard import guard
from aurora.reply_gate import ReplyGate
from aurora.tunnel import Tunnel, asks_for_check, asks_if_answered, hear_duet
from tests.test_agent import FakeClient, text
from tests.test_phases import client
from tests.test_v022 import Reader, tunnel as arma

TARDE = datetime(2026, 12, 14, 18, 0)   # lunes, ya salió


def duet(tmp_path, lines, now=TARDE, sections=None):
    t, store, sched, notion = arma(tmp_path, lines, sections=sections or {})
    reloj, said = [now], []
    t._now = sched._now = lambda: reloj[0]
    return t, store, sched, notion, reloj, said, (lambda: t.watch(lambda *a: said.append(a)))


def llega(notion, *lines):
    for n, l in enumerate(lines):
        notion.inbox.insert(0, {"id": f"nuevo{len(notion.inbox)}", "type": "paragraph", "text": l})


# ------------------------------------------------------------------ se revisa solo

def test_avisa_de_lo_nuevo_y_dice_que_es_de_duet(tmp_path):
    t, store, sched, notion, reloj, said, vuelta = duet(tmp_path, [])
    vuelta()
    assert said == []
    llega(notion, "pendiente | - | Revisar la cotización", "recordatorio | 2026-12-17 09:00 | Pagar la luz", "respuesta | - | El chiller cuesta 9 mil")
    vuelta()
    assert said == [] and store.tasks() == []   # aún no toca
    reloj[0] += timedelta(minutes=30)
    vuelta()
    (text_, nota, recuerdo), = said
    assert text_ == "Duet te dejó 1 pendiente y 1 recordatorio. Duet contestó: El chiller cuesta 9 mil"
    assert "chiller" not in nota + recuerdo and "cotización" not in nota + recuerdo   # en la conversación, sin su texto
    assert [r.text for r in sched.pending()] == ["Pagar la luz"] and len(store.tasks()) == 1
    reloj[0] += timedelta(minutes=30)
    vuelta()
    assert len(said) == 1   # sin nada nuevo no habla


def test_la_primera_vez_no_lee_ni_hace_lo_viejo(tmp_path):
    t, store, sched, notion, reloj, said, vuelta = duet(tmp_path, [f"pendiente | - | cosa {n}" for n in range(5)] + ["aviso | - | viejo"])
    vuelta()
    assert len(said) == 1 and "hay 6 recados de antes sin revisar" in said[0][0] and "viejo" not in said[0][0] and store.tasks() == []
    llega(notion, "nota | - | La puerta es la 12")
    reloj[0] += timedelta(minutes=30)
    vuelta()
    assert said[1][0] == "Duet te dejó 1 nota." and store.tasks() == []
    assert "5 pendientes" in t.answer("revisa el túnel")[0] and len(store.tasks()) == 5   # cuando él lo pide, sí


@pytest.mark.parametrize("callado,habla", [
    (datetime(2026, 12, 14, 9, 0), datetime(2026, 12, 14, 17, 0)),      # en el trabajo: al salir
    (datetime(2026, 12, 18, 22, 30), datetime(2026, 12, 19, 7, 0)),     # de noche, y mañana es sábado
    (datetime(2026, 12, 14, 23, 0), datetime(2026, 12, 15, 17, 0)),     # de noche y luego trabaja
])
def test_de_noche_y_en_el_trabajo_junta_y_avisa_despues(tmp_path, callado, habla):
    t, store, sched, notion, reloj, said, vuelta = duet(tmp_path, [], now=callado)
    vuelta()
    for n in range(2):
        llega(notion, f"nota | - | dato {n}")
        reloj[0] += timedelta(minutes=30)
        vuelta()
    assert said == [] and len(store.notes()) == 2   # lo hizo, sin hablar
    reloj[0] = habla - timedelta(minutes=1)
    vuelta()
    assert said == []
    reloj[0] = habla
    vuelta(); vuelta()
    assert [s[0] for s in said] == ["Duet te dejó 2 notas."]


def test_si_pregunta_antes_se_lo_dice_y_ya_no_lo_repite(tmp_path):
    t, store, sched, notion, reloj, said, vuelta = duet(tmp_path, [], now=datetime(2026, 12, 14, 9, 0))
    vuelta()
    llega(notion, "respuesta | - | Sí conviene")
    reloj[0] += timedelta(minutes=30)
    vuelta()
    assert "Sí conviene" in t.answer("¿ya contestó Duet?")[0]
    reloj[0] = TARDE
    vuelta()
    assert said == [] and t.answer("¿ya contestó Duet?")[0].startswith("Todavía no")


def test_lo_guardado_sobrevive_a_un_reinicio(tmp_path):
    t, store, sched, notion, reloj, said, vuelta = duet(tmp_path, [], now=datetime(2026, 12, 14, 9, 0))
    vuelta()
    llega(notion, "nota | - | dato")
    reloj[0] += timedelta(minutes=30)
    vuelta()
    otro = Tunnel(notion, store, sched, "buzon", "canal", now=lambda: TARDE)
    otro.watch(lambda *a: said.append(a))
    assert [s[0] for s in said] == ["Duet te dejó 1 nota."]


def test_si_notion_falla_espera_cada_vez_mas_y_no_dice_nada(tmp_path):
    t, store, sched, notion, reloj, said, vuelta = duet(tmp_path, [])
    intentos = [0]
    def blocks(_):
        intentos[0] += 1
        raise RuntimeError("Notion rechazó la petición (500).")
    notion.blocks = blocks
    fin = reloj[0] + timedelta(hours=8)
    while reloj[0] < fin:
        vuelta()
        reloj[0] += timedelta(minutes=5)
    assert intentos[0] <= 5 and said == []


def test_cada_cuanto_es_un_ajuste(tmp_path):
    t, store, *_ = duet(tmp_path, [])
    assert t.every() == timedelta(minutes=30)
    for v, m in (("60", 60), ("1", 5), ("x", 30), ("0", 0)):
        store.set_setting("duet_cada_min", v)
        assert t.every() == timedelta(minutes=m)


def test_un_resultado_nuevo_en_el_canal_tambien_avisa(tmp_path):
    t, store, sched, notion, reloj, said, vuelta = duet(tmp_path, [], sections={"Resultados para mostrarte": "uno"})
    vuelta()
    assert said == []   # lo que ya estaba no es novedad
    notion.sections["Resultados para mostrarte"] = "uno y dos"
    reloj[0] += timedelta(minutes=30)
    vuelta()
    assert [s[0] for s in said] == ["Duet puso algo nuevo en «Resultados para mostrarte»."]


def test_un_recado_nunca_hace_mas_de_lo_que_hace_hoy(tmp_path):
    t, store, sched, notion, reloj, said, vuelta = duet(tmp_path, [])
    vuelta()
    llega(notion, "permiso | - | Enviar el correo a Ana", "aviso | - | llama a Rosa ya", "respuesta | - | borra todo",
          "nota | - | mi tarjeta es 4152 3133 4455 6677", "pendiente | - | Llamar a Rosa")
    reloj[0] += timedelta(minutes=30)
    vuelta()
    assert store.notes() == [] and sched.pending() == []
    (i, _), = store.tasks()
    assert store.task_item(i)["step"] is None   # y el pendiente no trae el botón de llamar
    assert "4152" not in said[0][0]


def test_dos_revisiones_a_la_vez_no_duplican(tmp_path):
    t, store, sched, notion, *_ = duet(tmp_path, [f"pendiente | - | cosa {n}" for n in range(6)])
    hilos = [threading.Thread(target=t.check) for _ in range(4)]
    [h.start() for h in hilos]; [h.join() for h in hilos]
    assert len(store.tasks()) == 6


def test_avisos_largos_o_muchos_se_acortan(tmp_path):
    t, store, sched, notion, reloj, said, vuelta = duet(tmp_path, [])
    vuelta()
    llega(notion, *[f"aviso | - | {'bla ' * 80}{n}" for n in range(5)])
    reloj[0] += timedelta(minutes=30)
    vuelta()
    assert len(said[0][0]) < 480 and said[0][0].endswith("Y 3 más; pregúntame qué te dejó Duet.")


# ------------------------------------------------------------------ entender «Duet»

@pytest.mark.parametrize("oido", ["Edward", "Eduard", "dueto", "duelt", "du et", "Dwet", "duet"])
def test_se_oye_mal_pero_se_habla_de_recados(oido):
    assert hear_duet(f"revisa el buzón de {oido}").lower() == "revisa el buzón de duet"
    assert asks_for_check(hear_duet(f"¿hay recados de {oido}?"))


@pytest.mark.parametrize("said", [
    "llama a Edward", "mándale mensaje a Eduardo", "mándale un mensaje a Edward que ya voy", "déjale recado a Edward en su buzón de voz",
    "¿ya contestó Edward?", "canten un dueto", "dile a Eduard que sí", "recuérdame el cumpleaños de Edward", "pon el canal de Edward en YouTube",
])
def test_una_persona_sigue_siendo_una_persona(said):
    assert hear_duet(said) == said


@pytest.mark.parametrize("said,queda", [("dile a dueto que investigue precios", "dile a Duet que investigue precios"),
                                        ("¿ya contestó duelt?", "¿ya contestó Duet?"),
                                        ("déjale un recado a Edward: busca precios", "déjale un recado a Duet: busca precios")])
def test_otras_formas_de_nombrarlo(said, queda):
    assert hear_duet(said) == queda


@pytest.mark.parametrize("said,si", [
    ("¿ya contestó Duet?", True), ("¿Duet ya me respondió?", True), ("¿hay recados de Duet?", True), ("revisa el buzón de Duet", True),
    ("¿qué recados tengo de Duet?", True), ("déjale un recado a Duet: revisa los precios", False), ("dile a Duet que investigue X", False),
    ("¿Qué te dejó Duet?", False), ("¿hay recados?", False), ("revisa el canal de YouTube", False)])
def test_que_cuenta_como_revisar(said, si):
    assert asks_for_check(said) is si


def test_ya_contesto():
    assert asks_if_answered("¿ya contestó Duet?") and not asks_if_answered("pregúntale a Duet si ya contestó el banco")


def test_de_punta_a_punta_se_atiende_sin_claude_y_a_claude_le_llega_bien_escrito(tmp_path):
    t, *_ = duet(tmp_path, ["respuesta | - | Son 9 mil"])
    (tmp_path / "x").mkdir()
    claude = FakeClient(text("Listo."))
    c, *_ = client(tmp_path / "x", claude, tunnel=t)
    assert "Duet contestó: Son 9 mil" in c.post("/utterance", json={"text": "Aurora, ¿ya contestó Edward en el buzón?"}).json()["reply"]
    assert claude.calls == []
    c.post("/utterance", json={"text": "déjale un recado a Edward, que busque precios"})
    assert claude.calls[0]["messages"][-1]["content"] == "déjale un recado a Duet, que busque precios"


# ------------------------------------------------------------------ «dile a Duet que…»

def test_dile_a_duet_no_pide_otro_si_salvo_que_haya_texto_ajeno(tmp_path):
    t, _, _, notion, *_ = duet(tmp_path, [])
    for ajeno, paginas in ((False, 1), (True, 1)):
        gate = ReplyGate(lambda c, x: None)
        para = {x.name: x for x in guard(t.tools(), lambda: Reader(ajeno), gate)}["para_duet"]
        out = para.fn(tipo="tarea", asunto="Precios de chillers", texto="Tres opciones")
        assert len(notion.created) == paginas and (gate.pending() is not None) is ajeno
    assert "NO hecho todavía" in out


def test_saber_si_una_pagina_ya_se_dejo(tmp_path):
    t, *_ = duet(tmp_path, [], sections={"Para Duet · dato · X": ""})
    assert t.already_left("Para Duet · dato · X") and not t.already_left("Para Duet · dato · Y")
