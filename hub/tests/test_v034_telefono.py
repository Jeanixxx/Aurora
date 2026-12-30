"""0.34: lo que el teléfono 0.35 ya comprueba: a qué chat va un mensaje, si la música de verdad suena, y cuánto se le espera."""
import json
import sqlite3
import threading
import time
from datetime import datetime

import pytest
from fastapi.testclient import TestClient

from aurora.agent import Agent
from aurora.api import create_app
from aurora.chats import Chats, plano
from aurora.config import Config
from aurora.inbox import Inbox, Notification
from aurora.journal import Journal
from aurora.outbox import Outbox, partial, sonando
from aurora.phone_tools import phone_tools
from aurora.reply_gate import ReplyGate
from aurora.scheduler import Scheduler
from aurora.store import Store
from aurora.tools import build_tools
from tests.apps_simuladas import Telefono
from tests.test_agent import FakeCalendar, FakeClient, text, tool

WA, TG = "com.whatsapp", "org.telegram.messenger"


def chat(nombre, app=WA, grupo=False):
    return {"chat": nombre, "app": app, "app_name": {WA: "WhatsApp", TG: "Telegram"}[app], "group": grupo}


class Hub:
    """El hub de verdad (API, agente, compuerta) con un teléfono que contesta lo que se le diga por tipo de orden."""

    def __init__(self, *replies, tmp_path=None, wait=1.0, result_timeout=1.0, busy_wait=20.0, **otras):
        cfg, caja = Config(), {}
        self.outbox = Outbox()
        self.tel = Telefono(self.outbox, **{"reply": (True, "ok"), **otras})
        self.gate = ReplyGate(lambda c, t, app="": self.outbox.push({"type": "reply", "chat": c, "text": t, **({"app": app} if app else {})}))
        self.inbox = Inbox(cfg)
        self.tools = build_tools(Scheduler(Store(":memory:"), lambda r, d: None), self.inbox, FakeCalendar(), self.gate, chats=Chats(self.outbox, wait)) \
            + phone_tools(self.outbox, self.gate, wait=wait, di=lambda f: caja["a"].di(f))
        self.claude = FakeClient(*replies)
        self.agent = caja["a"] = Agent(self.claude, self.tools, cfg)
        self.t = {t.name: t.fn for t in self.tools}
        self.http = TestClient(create_app(self.agent, self.inbox, self.gate, self.outbox, result_timeout=result_timeout, busy_wait=busy_wait))

    def dice(self, t):
        return self.http.post("/utterance", json={"text": t, "voice": True}).json()

    def en_vivo(self, t):
        r = self.http.post("/utterance/stream", json={"text": t, "voice": True})
        l = [json.loads(x) for x in r.text.splitlines()]
        return [x["s"] for x in l if "s" in x], l[-1]

    def mandadas(self, tipo):
        return [{k: v for k, v in c.items() if k not in ("id", "type")} for c in self.tel.sent if c["type"] == tipo]


def con_chats(*chats, **kw):
    return Hub(chats=(True, json.dumps(list(chats))), **kw)


# ---------------------------------------------------------------- a qué chat

@pytest.mark.parametrize("dicho", ["Mamá", "mama", " MAMÁ  "])
def test_el_nombre_exacto_gana_sin_acentos_ni_mayusculas_aunque_haya_parecidos(dicho):
    h = con_chats(chat("Fiesta de mamá", grupo=True), chat("Mamá"), chat("Mamá de Ana", TG))
    out = h.t["draft_reply"](chat=dicho, text="Voy tarde")
    assert out == "BORRADOR NO enviado. Para Mamá, en WhatsApp: Voy tarde. ¿La envío?"
    assert h.gate.answer("sí") == "sent" and h.mandadas("reply") == [{"chat": "Mamá", "text": "Voy tarde", "app": WA}]


def test_un_grupo_se_nombra_como_grupo():
    h = con_chats(chat("Fiesta (3 mensajes)", grupo=True))
    assert "Para el grupo Fiesta (3 mensajes), en WhatsApp: ya voy. ¿La envío?" in h.t["draft_reply"](chat="fiesta", text="ya voy")


def test_el_mismo_nombre_en_dos_apps_se_pregunta_y_con_la_app_se_resuelve():
    h = con_chats(chat("Ana"), chat("Ana", TG), chat("Ana", TG, True))
    out = h.t["draft_reply"](chat="Ana", text="hola")
    assert "NO preparado" in out and "Ana (WhatsApp)" in out and "Ana (Telegram)" in out and "Ana (grupo, Telegram)" in out
    assert "¿La envío?" not in out and h.gate.pending() is None
    assert "Para Ana, en WhatsApp" in h.t["draft_reply"](chat="Ana", text="hola", app="Whats App")


def test_persona_y_grupo_iguales_en_la_misma_app_no_se_pueden_distinguir_y_se_dice():
    h = con_chats(chat("Ana"), chat("Ana", grupo=True))
    out = h.t["draft_reply"](chat="Ana", text="hola", app="WhatsApp")
    assert "Ana (WhatsApp); Ana (grupo, WhatsApp)" in out and "conteste él" in out and h.gate.pending() is None


def test_solo_parecidos_se_pregunta_cual():
    h = con_chats(chat("Ana López"), chat("Fiesta de Ana", grupo=True), chat("Banco", TG))
    out = h.t["draft_reply"](chat="Ana", text="hola")
    assert "no hay un chat que se llame exactamente «Ana»" in out and "Ana López (WhatsApp); Fiesta de Ana (grupo, WhatsApp)" in out and "Banco" not in out
    assert h.gate.pending() is None


def test_nadie_con_ese_nombre_lo_dice_y_nombra_a_quienes_si():
    out = con_chats(chat("Banco", TG)).t["draft_reply"](chat="Pedro", text="hola")
    assert "no hay un aviso reciente de «Pedro»" in out and "Banco (Telegram)" in out
    out = con_chats().t["draft_reply"](chat="Pedro", text="hola")
    assert "acaban de escribir" in out and "puede ser a" not in out


@pytest.mark.parametrize("r", [(False, "esta versión de Aurora no sabe hacer «chats»; actualiza la app"), (True, "no es json"), (True, '{"x": 1}')])
def test_con_un_telefono_de_antes_sigue_como_antes(r):
    h = Hub(chats=r)
    assert "Para Mamá: voy. ¿La envío?" in h.t["draft_reply"](chat="Mamá", text="voy")
    h.gate.answer("sí")
    assert h.mandadas("reply") == [{"chat": "Mamá", "text": "voy"}]


def test_si_el_telefono_no_contesta_no_se_propone_nada():
    h = Hub(chats=None, wait=0.05)
    assert "NO preparado" in h.t["draft_reply"](chat="Mamá", text="voy") and h.gate.pending() is None


def test_de_la_pregunta_al_envio_va_al_mismo_chat_aunque_llegue_otro_aviso():
    h = Hub(tool("draft_reply", chat="ana", text="ya voy"), text("¿La envío?"), chats=(True, json.dumps([chat("Ana", TG)])))
    assert h.dice("dile a ana que ya voy")["confirm"] is True
    h.tel.otras["chats"] = (True, json.dumps([chat("Ana"), chat("Ana", TG)]))   # mientras contestaba, otra Ana escribió por WhatsApp
    h.http.post("/notifications", json={"app": WA, "chat": "Ana", "text": "hola", "key": "k", "ts": datetime.now().isoformat(), "group": False})
    assert h.dice("sí")["reply"] == "Enviado." and h.mandadas("reply") == [{"chat": "Ana", "text": "ya voy", "app": TG}]


def test_si_el_telefono_no_lo_envio_se_dice_por_que():
    h = Hub(tool("draft_reply", chat="Ana", text="ya voy"), text("¿La envío?"), chats=(True, json.dumps([chat("Ana")])),
            reply=(False, "la notificación de Ana ya expiró"))
    h.dice("dile a ana que ya voy")
    assert "ya expiró" in h.dice("sí")["reply"]


def test_plano_es_como_el_del_telefono():
    assert plano("Familia  Pérez (12 mensajes nuevos)") == plano("familia perez") == "familia perez"


# ---------------------------------------------------------------- avisos de grupo

def test_un_aviso_de_grupo_se_guarda_y_se_le_dice_al_modelo(tmp_path):
    ruta = str(tmp_path / "a.db")
    inbox = Inbox(Config(), store=Store(ruta), now=lambda: datetime(2026, 12, 30, 9))
    c = TestClient(create_app(Agent(FakeClient(), [], Config()), inbox, ReplyGate(lambda a, b: None), Outbox()))
    base = {"app": WA, "text": "hola", "ts": "2026-12-30T08:00:00"}
    c.post("/notifications/sync", json={"items": [{**base, "chat": "Fiesta", "key": "1", "group": True}, {**base, "chat": "Ana", "key": "2"},
                                                  {**base, "chat": "Rara", "key": "3", "group": "quién sabe"}]})
    otra = Inbox(Config(), store=Store(ruta), now=lambda: datetime(2026, 12, 30, 9))
    assert {n.chat: n.group for n in otra.unread()} == {"Fiesta": True, "Ana": False, "Rara": False}
    lee = {t.name: t.fn for t in build_tools(Scheduler(Store(":memory:"), lambda r, d: None), otra, FakeCalendar(), ReplyGate(lambda a, b: None))}["read_notifications"]
    assert "Fiesta (grupo): hola" in lee() and "Ana: hola" in lee()


def test_una_base_de_antes_se_abre_y_el_hub_de_antes_abre_la_nueva(tmp_path):
    ruta = str(tmp_path / "a.db")
    db = sqlite3.connect(ruta)
    db.execute("CREATE TABLE notifications (key TEXT PRIMARY KEY, app TEXT NOT NULL, chat TEXT, text TEXT, ts TEXT NOT NULL, seen INTEGER NOT NULL DEFAULT 0)")
    db.execute("INSERT INTO notifications VALUES ('k', 'wa', 'Ana', 'hola', '2026-12-30T08:00:00', 0)")
    db.commit(); db.close()
    s = Store(ruta)
    assert [(n.chat, n.group) for n in s.load_notifications()] == [("Ana", False)]
    s.save_notification(Notification("wa", "Fiesta", "x", "g", datetime(2026, 12, 30), group=True))
    db = sqlite3.connect(ruta)   # lo que escribe la versión anterior
    db.execute("INSERT OR REPLACE INTO notifications (key, app, chat, text, ts, seen) VALUES ('z', 'wa', 'Eva', 'y', '2026-12-30T08:00:00', 0)")
    db.commit()
    assert len(Store(ruta).load_notifications()) == 3


def test_saber_que_es_un_grupo_actualiza_el_aviso_que_ya_estaba():
    i = Inbox(Config(), now=lambda: datetime(2026, 12, 30, 9))
    n = Notification("wa", "Fiesta", "x", "g", datetime(2026, 12, 30, 8))
    i.sync([n])
    i.sync([Notification("wa", "Fiesta", "x", "g", datetime(2026, 12, 30, 8), group=True)])
    assert i.unread()[0].group is True


# ---------------------------------------------------------------- música: lo que de verdad pasó

@pytest.mark.parametrize("acuse,dice,anota", [
    ((True, "ok|sonando=Cielo — Ana B"), "Puse «Cielo — Ana B» en Spotify.", "Puse «Cielo — Ana B» en Spotify."),
    ((True, "ok"), "Listo, busqué música «cielo» en Spotify.", "Busqué música: cielo"),
    ((True, "ok, Spotify ya suena con Otra — Eva, pero no sé si es lo que pediste"), "Spotify ya suena con Otra — Eva, pero no sé si es lo que pediste.", None),
    ((False, "abrí Spotify, pero no empezó a sonar"), "No pude hacerlo: abrí Spotify, pero no empezó a sonar", None),
    ((False, "no_instalada"), "Spotify no está instalada en el teléfono; no abrí otra app.", None),
    ((True, "ok, no pude volver a bloquear la pantalla: bloquéala tú|sonando=Cielo"), "Puse «Cielo» en Spotify. No pude volver a bloquear la pantalla: bloquéala tú.",
     "Puse «Cielo» en Spotify. No pude volver a bloquear la pantalla: bloquéala tú."),
])
def test_se_dice_y_se_anota_lo_que_paso_con_la_musica(tmp_path, acuse, dice, anota):
    h = Hub(music=acuse)
    j = Journal(Store(str(tmp_path / "a.db")), now=lambda: datetime(2026, 12, 30, 9))
    pon = {t.name: t.fn for t in j.watch(h.tools)}["play_music"]
    assert pon(query="cielo") == dice
    assert [x.split(" ", 2)[2] for x in j.recent()] == ([anota] if anota else [])


@pytest.mark.parametrize("query", ["", "música", "algo de música", "Pon una canción", "pon algo"])
def test_pon_musica_sin_decir_cual_sigue_lo_ultimo_y_no_pregunta(query):
    h = Hub(media=(True, "ok|sonando=Cielo — Ana B"))
    assert h.t["play_music"](query=query) == "Suena «Cielo — Ana B»." and h.mandadas("media") == [{"action": "play"}] and h.mandadas("music") == []


def test_pon_musica_en_otra_app_la_abre_ahi():
    h = Hub(music=(True, "ok"))
    h.t["play_music"](app="YouTube Music")
    assert h.mandadas("music") == [{"query": "", "app": "youtube_music"}]


def test_pedir_algo_concreto_si_se_busca():
    h = Hub(music=(True, "ok"))
    h.t["play_music"](query="algo tranquilo")
    assert h.mandadas("music") == [{"query": "algo tranquilo", "app": "spotify"}]


@pytest.mark.parametrize("accion,acuse,dice", [("next", (True, "ok|sonando=Otra"), "Ahora suena «Otra»."), ("pause", (True, "ok"), "Listo: pausar."),
                                               ("pause", (True, "ok, no había nada sonando"), "No había nada sonando."),
                                               ("next", (False, "le pedí la siguiente a Spotify, pero no cambió la canción"), "No pude hacerlo: le pedí la siguiente a Spotify, pero no cambió la canción")])
def test_los_botones_tambien_dicen_lo_que_paso(accion, acuse, dice):
    assert Hub(media=acuse).t["media"](action=accion) == dice


def test_una_app_o_una_ruta_que_no_se_abrio_no_se_anota(tmp_path):
    h = Hub(open_app=(False, "varias: Notas, Notas Pro"), navigate=(True, "ok, no pude volver a bloquear la pantalla: bloquéala tú"))
    j = Journal(Store(str(tmp_path / "a.db")), now=lambda: datetime(2026, 12, 30, 9))
    t = {t.name: t.fn for t in j.watch(h.tools)}
    assert "varias" in t["open_app"](name="notas")
    assert t["navigate"](destination="casa").startswith("Abrí la navegación a casa. No pude volver a bloquear")
    assert [x.split(" ", 2)[2] for x in j.recent()] == ["Abrí la ruta a casa"]


def test_lo_que_suena_se_lee_del_acuse():
    assert sonando("ok|sonando=A — B") == "A — B" and sonando("ok") == "" and sonando("") == "" and len(sonando("ok|sonando=" + "x" * 900)) == 200


# ---------------------------------------------------------------- llamadas

@pytest.mark.parametrize("acuse,dice", [
    ("ok|nombre=Rosa Pérez", "Llamando a Rosa Pérez."), ("ok|parcial=1|nombre=Rosa Pérez", "Llamando a Rosa Pérez, que es lo más parecido a «Rosa» en sus contactos."),
    ("ok", "Llamando a Rosa."), ("ok, abrí el marcador: toca llamar|parcial=1|nombre=Rosa Pérez", "Abrí el marcador: toca llamar. Es para Rosa Pérez."),
    ("ok, no pude volver a bloquear la pantalla: bloquéala tú|nombre=Rosa Pérez", "Llamando a Rosa Pérez. No pude volver a bloquear la pantalla: bloquéala tú."),
])
def test_al_llamar_se_dice_a_quien_de_verdad(acuse, dice):
    h = Hub(tool("call", contact="Rosa"), text("¿Llamo a Rosa?"), call=(True, acuse))
    h.dice("llama a rosa")
    assert h.dice("sí")["reply"] == dice


def test_partial_no_confunde_los_datos_con_la_nota():
    assert partial("ok|parcial=1|nombre=Rosa") is None


# ---------------------------------------------------------------- cuánto se espera

def test_lo_que_el_telefono_ya_recogio_se_espera_mas():
    o = Outbox()
    cid = o.push({"type": "music"})
    o.pop_all()
    threading.Timer(0.4, lambda: o.report(cid, True, "ok")).start()
    assert o.espera(cid, 3.0, 0.1) == (True, "ok")


def test_lo_que_nadie_recogio_no_se_espera_de_mas_y_se_retira():
    o = Outbox()
    cid = o.push({"type": "music"})
    t0 = time.monotonic()
    assert o.espera(cid, 5.0, 0.1) is None and time.monotonic() - t0 < 1 and o.pop_all() == []


def test_si_el_usuario_pide_otra_cosa_la_espera_larga_se_corta():
    o = Outbox()
    cid = o.push({"type": "music"})
    o.pop_all()
    threading.Timer(0.3, o.prisa).start()
    t0 = time.monotonic()
    assert o.espera(cid, 10.0, 0.1) is None and time.monotonic() - t0 < 1.5


def test_la_prisa_de_antes_no_corta_una_espera_nueva():
    o = Outbox()
    o.prisa()
    cid = o.push({"type": "music"})
    o.pop_all()
    threading.Timer(0.4, lambda: o.report(cid, True, "ok")).start()
    assert o.espera(cid, 3.0, 0.1) == (True, "ok")


def lenta(h, tipo, segundos, detalle="ok"):
    """El teléfono recoge la orden y tarda en cumplirla."""
    def cumple(c):
        threading.Timer(segundos, lambda: h.outbox.report(c["id"], True, detalle)).start()
        return None
    h.tel.otras[tipo] = cumple


def test_mientras_se_espera_la_musica_llegan_avisos_y_acuses_y_otra_peticion_no_se_queda_esperando(monkeypatch):
    h = Hub(tool("play_music", query="cielo"), text("Le pedí la música."), text("Son las nueve."), wait=0.2)
    lenta(h, "music", 30)
    r = {}
    primero = threading.Thread(target=lambda: r.update(a=h.dice("pon cielo")))
    primero.start()
    time.sleep(0.5)
    t0 = time.monotonic()
    aviso = h.http.post("/notifications", json={"app": WA, "chat": "Ana", "text": "hola", "key": "k", "ts": datetime.now().isoformat()})
    acuse = h.http.post("/results", json={"id": "otra", "ok": True})
    assert aviso.json() == {"accepted": True} and acuse.json() == {"recorded": False} and time.monotonic() - t0 < 1
    assert h.dice("qué hora es")["reply"] == "Son las nueve." and time.monotonic() - t0 < 3
    primero.join(5)
    assert "no confirmó" in h.claude.calls[1]["messages"][-1]["content"][0]["content"]


def test_en_vivo_dice_un_momento_si_tarda_y_no_queda_en_la_respuesta(monkeypatch):
    monkeypatch.setattr(Outbox.espera, "__defaults__", (8.0, None, 0.2, 0.0))
    h = Hub(tool("play_music", query="cielo"), text("Ya suena."))
    lenta(h, "music", 0.6, "ok|sonando=Cielo")
    h.claude.messages.stream = _en_vivo(h.claude)
    frases, fin = h.en_vivo("pon cielo")
    assert frases == ["Un momento, señor.", "Ya suena."] and fin["reply"] == "Ya suena."


def test_en_vivo_tras_un_si_tambien_y_la_respuesta_no_se_queda_sin_voz(monkeypatch):
    monkeypatch.setattr(Outbox.espera, "__defaults__", (8.0, None, 0.2, 0.0))
    h = Hub(tool("call", contact="Rosa"), text("¿Llamo a Rosa?"))
    lenta(h, "call", 0.6)
    h.dice("llama a rosa")
    frases, fin = h.en_vivo("sí")
    assert frases == ["Un momento, señor.", "Llamando a Rosa."] and fin["reply"] == "Llamando a Rosa."


def test_si_no_tarda_no_dice_nada_de_mas():
    h = Hub(tool("call", contact="Rosa"), text("¿Llamo a Rosa?"), call=(True, "ok"))
    h.dice("llama a rosa")
    assert h.en_vivo("sí")[0] == []


def _en_vivo(claude):
    """Un messages.stream mínimo sobre las respuestas del Claude falso."""
    class Vivo:
        def __init__(self, **kw):
            self.r = claude._create(**kw)

        def __enter__(self):
            return self

        def __exit__(self, *a):
            return False

        @property
        def text_stream(self):
            return iter([b.text for b in self.r.content if b.type == "text"])

        def get_final_message(self):
            return self.r
    return Vivo
