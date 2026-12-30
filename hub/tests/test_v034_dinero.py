"""0.34, punto 22: la «mente financiera». Montos y nombres inventados."""
import json
import random
import threading
import time
from datetime import date, datetime, timedelta

import pytest
from fastapi.testclient import TestClient

from aurora import dinero as D
from aurora.api import create_app
from aurora.dinero import Dinero, avisos, dinero_tools, lee, para_hoy
from aurora.outbox import Outbox
from aurora.reply_gate import ReplyGate
from aurora.store import Store

AHORA = datetime(2027, 3, 8, 18, 30)   # lunes; la siguiente quincena es el lunes 15


def ms(y, m, d, h=12):
    return int(datetime(y, m, d, h).timestamp() * 1000)


def sub(name, amount, next_, every="monthly"):
    return {"name": name, "amount": amount, "every": every, "next": next_, "account": "Banco"}


def mov(at, amount, que="Tacos", tipo="gasto", cat="comida", cuenta="Banco"):
    return {"at": at, "type": tipo, "description": que, "amount": amount, "direction": "in" if tipo == "ingreso" else "out", "category": cat, "account": cuenta}


def pago(days=(15, 31), amount=4000, next_=ms(2027, 3, 15), extra=None, configured=True):
    return {"days": list(days), "extra": extra, "amount": amount, "next": next_, "configured": configured}


def snap(disponible=2000, ahora=AHORA, **k):
    return {"v": 1, "v2": True, "at": int(ahora.timestamp() * 1000) - 60_000, "totals": {"available": disponible}, "accounts": [{"name": "Banco", "type": "débito", "balance": disponible}],
            "cards": [], "loans": [], "upcoming": [], "movements": [], "subscriptions": [], "goals": [], "payday": pago(), "cushion": 300, "savePerPay": None, "spending": None, **k}


def foto(s=None, ahora=AHORA, **k):
    f, motivo = lee(s or snap(ahora=ahora, **k), ahora)
    assert f is not None, motivo
    return f


# ---------------------------------------------------------------- cuánto queda para hoy

def test_quincena_normal():
    f = foto(subscriptions=[sub("Música", 100, ms(2027, 3, 12)), sub("Renta", 900, ms(2027, 3, 20))])
    h = para_hoy(f)                          # (2000 − 300 − 100) / 7 días; la renta es después del pago
    assert (h.puede, h.hasta) == (160000 // 7, date(2027, 3, 15))
    assert h.linea == "Hoy puedes gastar $228, hasta el lunes 15"
    assert "quité $300 de colchón y $100 que te cobran antes (Música)" in D.hoy(f)


def test_colchon_por_omision_y_en_cero():
    s = snap()
    del s["cushion"]
    assert foto(s).colchon == 30000
    assert foto(cushion=0).colchon == 0


def test_gastar_hoy_baja_lo_de_hoy_justo_en_eso_y_no_mas():
    antes = para_hoy(foto(disponible=1700))
    desp = para_hoy(foto(disponible=1650, movements=[mov(ms(2027, 3, 8, 9), 50)]))
    assert antes.puede == 20000 and desp.puede == 15000 and desp.diario == 20000
    assert "Ya descontado lo que gastaste hoy, $50" in D.hoy(foto(disponible=1650, movements=[mov(ms(2027, 3, 8, 9), 50)]))


def test_si_ya_se_paso_dice_lo_de_manana():
    h = para_hoy(foto(disponible=1100, movements=[mov(ms(2027, 3, 8, 9), 600)]))
    assert h.puede < 0
    assert h.linea == "Por hoy ya gastaste lo que tocaba; desde mañana, $133 al día, hasta el lunes 15"


def test_lo_pagado_con_tarjeta_no_baja_el_efectivo_de_hoy():
    s = snap(1700, cards=[{"name": "Oro", "limit": 5000, "owed": 50}], movements=[mov(ms(2027, 3, 8, 9), 50, cuenta="Oro")])
    assert para_hoy(foto(s)).puede == 20000


def test_el_cobro_del_mismo_dia_del_pago_sale_de_ese_pago():
    assert para_hoy(foto(disponible=1700, subscriptions=[sub("Renta", 900, ms(2027, 3, 15))])).puede == 20000
    assert para_hoy(foto(disponible=1700, subscriptions=[sub("Renta", 700, ms(2027, 3, 14))])).puede == 10000


def test_un_extra_chico_antes_de_la_quincena_no_invita_a_gastarse_todo():
    # mañana llegan $70: hasta mañana «alcanzaría» para $1,400 en un día; manda el tramo hasta la quincena
    h = para_hoy(foto(disponible=1700, payday=pago(extra={"day": 9, "amount": 70})))
    assert (h.puede, h.hasta) == ((140000 + 7000) // 7, date(2027, 3, 15))


def test_la_razon_dice_lo_que_llega_antes_y_el_ahorro():
    k = dict(savePerPay={"kind": "amount", "value": 500})
    t = D.hoy(foto(disponible=1700, payday=pago(extra={"day": 9, "amount": 70}), **k))
    assert "quité $300 de colchón y $500 de ahorro; conté $70 que te llegan antes." in t
    t = D.hoy(foto(disponible=600, **k))
    assert t.startswith("Hoy no queda nada libre si apartas tu ahorro, hasta el lunes 15.") and "Sin apartarlo quedarían $300." in t


def test_un_extra_grande_marca_hasta_cuando():
    h = para_hoy(foto(disponible=700, payday=pago(extra={"day": 10, "amount": 3000})))
    assert (h.puede, h.hasta) == (20000, date(2027, 3, 10))
    assert h.linea == "Hoy puedes gastar $200, hasta el miércoles 10"


def test_un_extra_sin_monto_no_cuenta():
    assert para_hoy(foto(disponible=1700, payday=pago(extra={"day": 10, "amount": None}))).hasta == date(2027, 3, 15)


@pytest.mark.parametrize("ahora,dias,sigue", [
    (datetime(2027, 2, 16, 9), (15, 31), date(2027, 2, 28)),      # febrero: el último día es el 28
    (datetime(2028, 2, 16, 9), (15, 30), date(2028, 2, 29)),      # bisiesto
    (datetime(2027, 4, 16, 9), (15, 31), date(2027, 4, 30)),
    (datetime(2027, 12, 31, 9), (10, 24), date(2028, 1, 10)),     # cambia el año
    (datetime(2027, 3, 1, 9), (13, 27), date(2027, 3, 13)),       # cae en sábado: la fecha tal cual
])
def test_dias_de_pago_en_meses_cortos_y_fin_de_semana(ahora, dias, sigue):
    assert para_hoy(foto(ahora=ahora, payday=pago(dias, next_=None))).hasta == sigue


def test_saldo_negativo_y_faltante():
    h = para_hoy(foto(disponible=-150))
    assert h.puede < 0 and h.linea == "Hoy mejor no gastes: te faltan $450 para cubrir lo de aquí al lunes 15"


def test_dia_de_pago_sin_anotar_y_ya_anotado():
    hoy = datetime(2027, 3, 15, 9)
    sin = para_hoy(foto(ahora=hoy, disponible=500, payday=pago(next_=ms(2027, 3, 15))))
    # lo de antes del pago ($200) o el reparto de la quincena (500 + 4000 − 300) / 16, lo que sea menor
    assert (sin.puede, sin.hasta) == (20000, date(2027, 3, 15)) and "antes de que caiga tu pago" in sin.linea
    s = snap(4500, hoy, payday=pago(next_=ms(2027, 3, 31)), movements=[mov(ms(2027, 3, 15, 8), 4000, "Nómina", "ingreso", "salario")])
    con = para_hoy(foto(s, hoy))
    assert (con.puede, con.hasta) == (420000 // 16, date(2027, 3, 31))


def test_pago_reciente_que_no_se_ve_anotado_se_dice():
    ayer = datetime(2027, 3, 16, 9)
    assert para_hoy(foto(ahora=ayer, payday=pago(next_=ms(2027, 3, 31)))).linea.startswith("No veo anotado tu pago del 15. Sin él: hoy puedes")
    s = snap(ahora=ayer, movements=[mov(ms(2027, 3, 15, 8), 4000, "Nómina", "ingreso", "otro")])
    assert "No veo" not in para_hoy(foto(s, ayer)).linea


def test_sueldo_anotado_el_viernes_por_un_pago_en_domingo():
    lunes, movs = datetime(2027, 3, 13, 9), [mov(ms(2027, 3, 12), 4000, "Nómina", "ingreso", "salario")]
    f = foto(ahora=lunes, payday=pago(), movements=movs)
    assert para_hoy(f).hasta == date(2027, 3, 31)       # el del 15 ya llegó: no se cuenta dos veces
    f = foto(ahora=datetime(2027, 3, 15, 9), payday=pago(), movements=movs)
    assert not f.pago_hoy and para_hoy(f).hasta == date(2027, 3, 31)


# ---------------------------------------------------------------- cobros

def fechas(f, hasta):
    return [(c.dia.isoformat()[5:], c.monto // 100) for c in f.cobros(hasta)]


def test_semanal_quincenal_anual_y_cada_pago():
    f = foto(subscriptions=[sub("Agua", 10, ms(2027, 3, 9), "weekly"), sub("Limpieza", 20, ms(2027, 3, 10), "biweekly"), sub("Dominio", 30, ms(2027, 3, 11), "yearly"),
                            sub("Tanda", 40, ms(2027, 3, 15), "payday")])
    assert fechas(f, date(2027, 4, 1)) == [("03-09", 10), ("03-10", 20), ("03-11", 30), ("03-15", 40), ("03-16", 10), ("03-23", 10), ("03-24", 20), ("03-30", 10), ("03-31", 40)]
    assert sum(1 for c in f.cobros(date(2028, 3, 12)) if c.nombre == "Dominio") == 2


def test_mensual_del_31_vuelve_al_31():
    f = foto(ahora=datetime(2027, 1, 30, 9), subscriptions=[sub("Gym", 10, ms(2027, 1, 31))])
    assert [d for d, _ in fechas(f, date(2027, 4, 1))] == ["01-31", "02-28", "03-31"]


def test_un_cobro_en_dos_listas_cuenta_una_vez_y_dos_iguales_legitimos_dos():
    f = foto(subscriptions=[sub("Moto", 500, ms(2027, 3, 10)), sub("Gym", 80, ms(2027, 3, 10)), sub("Gym", 80, ms(2027, 3, 10)), sub("Pase", 500, ms(2027, 3, 10))],
             loans=[{"name": "Préstamo moto", "owed": 9000, "payment": 500, "next": ms(2027, 3, 10)}],
             upcoming=[{"concept": "Moto", "card": "", "amount": 500, "due": ms(2027, 3, 10)}])
    assert sorted(m for _, m in fechas(f, date(2027, 3, 14))) == [80, 80, 500, 500]


def test_prestamo_termina_y_mensualidad_vencida_cuenta_hoy():
    f = foto(loans=[{"name": "Tía", "owed": 250, "payment": 100, "next": ms(2027, 3, 10)}], cards=[{"name": "Oro", "limit": 9000, "owed": 300}],
             upcoming=[{"concept": "Celular", "card": "Oro", "amount": 150, "due": ms(2027, 3, 2)}])
    assert fechas(f, date(2027, 8, 1)) == [("03-08", 150), ("03-10", 100), ("04-02", 150), ("04-10", 100), ("05-10", 50)]
    # lo vencido el 28 no se salta el 28 que sigue
    f = foto(ahora=datetime(2027, 3, 1, 9), cards=[{"name": "Oro", "limit": 9000, "owed": 300}], upcoming=[{"concept": "Celular", "card": "Oro", "amount": 150, "due": ms(2027, 2, 28)}])
    assert fechas(f, date(2027, 8, 1)) == [("03-01", 150), ("03-28", 150)]


def test_lo_que_ya_se_pago_y_se_anoto_no_se_descuenta_otra_vez():
    antes = para_hoy(foto(disponible=1800, subscriptions=[sub("Música", 100, ms(2027, 3, 8))]))
    s = snap(1700, subscriptions=[sub("Música", 100, ms(2027, 3, 8))], movements=[mov(ms(2027, 3, 8, 9), 100, "Pago música")])
    assert antes.puede == para_hoy(foto(s)).puede == 20000


def test_lo_que_no_tiene_fecha_se_dice_y_no_se_inventa():
    f = foto(cards=[{"name": "Oro", "limit": 5000, "owed": 700}])
    assert "No conté $700 de Oro: Ábaco no sabe qué día se paga." in D.hoy(f)


# ---------------------------------------------------------------- ahorro, metas y dinero para gastar

def test_ahorro_de_la_quincena_se_quita_hasta_que_se_aparta():
    k = dict(savePerPay={"kind": "amount", "value": 350})
    assert para_hoy(foto(disponible=1700, **k)).puede == 15000
    ya = [mov(ms(2027, 3, 2), 350, "Aporte a Viaje", "aporte_ahorro", "")]
    assert para_hoy(foto(disponible=1350, movements=ya, **k)).puede == 15000
    assert foto(savePerPay={"kind": "percent", "value": 10}).ahorro == 40000


def test_la_meta_con_fecha_pide_lo_suyo():
    # faltan $900 y quedan el periodo actual y los pagos del 15 y del 31
    f = foto(disponible=1700, goals=[{"name": "Viaje", "target": 1000, "saved": 100, "due": ms(2027, 4, 10)}])
    assert f.ahorro == 30000 and para_hoy(f).puede == (140000 - 30000) // 7
    assert "Aparta $300 de cada pago para llegar el sábado 10 de abril" in D.metas(f)


def test_meta_imposible_no_vacia_el_dia_y_propone_fecha():
    f = foto(disponible=1700, payday=pago(amount=1000), goals=[{"name": "Coche", "target": 90000, "saved": 0, "due": ms(2027, 5, 1)}])
    assert para_hoy(f).puede == 20000
    t = D.metas(f)
    assert "no cabe" in t and "te sobran como $1,000" in t and "Una fecha realista es el sábado 30 de noviembre de 2030" in t   # 90 pagos


def test_meta_nueva_dice_como_guardarla():
    t = D.metas(foto(), "Bici", 80000 * 10, date(2027, 5, 1))
    assert "Aparta $2,000 de cada pago" in t and "herramienta=crear_meta" in t       # 15 y 31 de marzo, 15 y 30 de abril
    assert "No hay metas" in D.metas(foto())
    assert "sin fecha" in D.metas(foto(savePerPay={"kind": "amount", "value": 500}, goals=[{"name": "Fondo", "target": 1000, "saved": 0, "due": None}]))


def test_dinero_para_gastar_es_otro_limite():
    s = snap(5000, spending={"amount": 700, "from": ms(2027, 3, 8, 8), "until": ms(2027, 3, 14, 23), "spent": 70}, movements=[mov(ms(2027, 3, 8, 9), 70)])
    h = para_hoy(foto(s))
    assert (h.puede, h.hasta) == (3000, date(2027, 3, 14))


# ---------------------------------------------------------------- ¿me alcanza? y ¿cuándo?

def test_semaforo():
    f = foto(disponible=1500, subscriptions=[sub("Moto", 1000, ms(2027, 3, 11))])
    assert D.alcanza(f, 2000)[0] == "verde"
    color, por = D.alcanza(f, 60000)
    assert color == "rojo" and por == "No lo compres: te quedarían $900 y el jueves 11 te cobran $1,000 de Moto"
    assert D.alcanza(f, 200000) == ("rojo", "No lo compres: cuesta $2,000 y tienes $1,500")
    assert D.alcanza(foto(disponible=1500), 130000)[1] == "No lo compres: te quedarían $200, menos que tu colchón de $300"
    assert D.alcanza(foto(disponible=1700), 10000)[0] == "verde"
    assert D.alcanza(foto(disponible=1700), 120000)[0] == "amarillo"


def test_amarillo_compara_con_lo_que_gasta_de_costumbre():
    movs = [mov(ms(2027, 3, 7) - i * 86400000, 90) for i in range(28)]
    color, por = D.alcanza(foto(disponible=1700, movements=movs), 90000)
    assert color == "amarillo" and "$71 al día" in por and "normalmente gastas $90" in por
    assert D.alcanza(foto(disponible=1700, movements=movs), 70000)[0] == "verde"


def test_amarillo_si_se_come_el_ahorro():
    color, por = D.alcanza(foto(disponible=1700, savePerPay={"kind": "amount", "value": 1000}), 50000)
    assert color == "amarillo" and "ahorro de $1,000" in por


def test_un_cobro_despues_del_pago_que_ya_no_saldria_es_rojo():
    f = foto(disponible=1000, payday=pago(amount=500), subscriptions=[sub("Seguro", 1000, ms(2027, 3, 18), "yearly")])
    assert D.alcanza(f, 10000)[0] == "verde"
    color, por = D.alcanza(f, 30000)
    assert color == "rojo" and "aun con lo que te llega" in por and "Seguro" in por


def test_cuando_lo_compro():
    f = foto(disponible=1000)
    assert D.primera_fecha(f, 200000) == date(2027, 3, 15)
    assert D.primera_fecha(f, 800000) == date(2027, 3, 31)
    assert "el lunes 15 sin tocar colchón ni ahorro" in D.cuando(f, 200000, "unos tenis")
    assert D.cuando(foto(), 5000).startswith("Hoy mismo")
    assert "Lo puedes comprar" in D.me_alcanza(f, 200000)


def test_cuando_cuenta_el_gasto_de_costumbre_y_el_ahorro():
    movs = [mov(ms(2027, 3, 7) - i * 86400000, 100) for i in range(28)]
    # sin gastar: el 15. Gastando 100 al día y con la quincena por delante, ya no
    assert D.primera_fecha(foto(disponible=1000), 260000) == date(2027, 3, 15)
    assert D.primera_fecha(foto(disponible=1000, movements=movs), 260000) == date(2027, 3, 31)
    assert D.primera_fecha(foto(disponible=1000, savePerPay={"kind": "amount", "value": 3000}), 200000) > date(2027, 3, 15)


def test_si_no_alcanza_en_seis_meses_dice_cuanto_apartar():
    f = foto(disponible=500, payday=pago(amount=1000), subscriptions=[sub("Renta", 1900, ms(2027, 3, 20))])
    t = D.cuando(f, 1200000)
    assert D.primera_fecha(f, 1200000) is None
    assert "en seis meses no alcanza" in t and "apartar $1,000 de cada pago" in t and "te sobran como $50" in t


def test_a_meses_solo_advierte():
    t = D.me_alcanza(foto(), 600000, "una tele", 12)
    assert t.startswith("A meses o a crédito no te lo recomiendo: serían $500 al mes por 12 meses, otra deuda. De contado: Semáforo rojo")


# ---------------------------------------------------------------- si falta algo, no hay número

def test_falta_un_dato_a_la_vez():
    t = D.hoy(foto(payday=pago(configured=False, amount=None)))
    assert "¿Qué días del mes le pagan?" in t and "$" not in t and "cada pago" not in t and "configurar_finanzas" in t
    t = D.cuando(foto(payday=pago(amount=None)), 5000)
    assert "¿De cuánto es cada pago?" in t and "$" not in t and "días del mes" not in t
    assert para_hoy(foto(payday=pago(amount=None))).puede > 0   # para hoy no hace falta el sueldo
    assert D.alcanza(foto(payday=pago(amount=None)), 5000)[0] == "verde"


@pytest.mark.parametrize("cambia,dice", [
    ({"v2": None}, "actualiza Ábaco"), ({"at": ms(2027, 3, 6)}, "vieja (del 6/3)"), ({"at": None}, "vieja"), ({"v": 2}, "No pude leer"),
    ({"totals": {}, "accounts": []}, "no trae cuánto dinero"),
])
def test_copia_vieja_v1_o_rota_no_da_numeros(cambia, dice):
    f, motivo = lee({**snap(), **cambia}, AHORA)
    assert f is None and dice in motivo and "$" not in motivo
    assert avisos({**snap(), **cambia}, AHORA, {}) == []


def test_datos_mal_formados_no_tumban_nada():
    f = foto(subscriptions=[None, {"name": None, "amount": "x"}, sub("Bien", "1,000.50", ms(2027, 3, 9))], loans="no", goals=[{"target": "nan"}], upcoming=[{"amount": True}],
             movements=[{"at": "ayer"}, 3, {"at": 1e30, "amount": 1}], payday={**pago(), "days": ["x", 15, 99, True]}, savePerPay=[], spending={"amount": None}, cushion="inf")
    assert [c.monto for c in f.cobros(date(2027, 3, 14))] == [100050] and f.dias == [15] and f.colchon == 30000
    for c in (D.hoy, D.resumen, D.metas):
        assert c(f)


def test_centavos_exactos():
    assert [D.centavos(x) for x in (0.1 + 0.2, "1,234.565", 1e12, None, True, "nan")] == [30, 123457, None, None, None, None]
    assert (D.pesos(123450), D.pesos(100000), D.pesos(-5)) == ("$1,234.50", "$1,000", "-$0.05")
    f = foto(disponible=1000.10, cushion=0, subscriptions=[sub(f"S{i}", 0.1, ms(2027, 3, 9)) for i in range(11)])
    assert para_hoy(f).dinero == 100010 - 110


# ---------------------------------------------------------------- propiedades

def azar(r, disponible, gastos=()):
    dia = lambda: ms(2027, 3, 8) + r.randrange(0, 40) * 86400000
    movs = [mov(ms(2027, 3, 7) - r.randrange(0, 30) * 86400000, r.randrange(10, 400)) for _ in range(r.randrange(0, 40))]
    return snap(disponible, subscriptions=[sub(f"Cosa {i}", r.randrange(20, 900), dia(), r.choice(["weekly", "biweekly", "monthly", "yearly", "payday"])) for i in range(r.randrange(0, 5))],
                loans=[{"name": "Prés", "owed": r.randrange(100, 5000), "payment": r.randrange(50, 700), "next": dia()}] * r.randrange(0, 2),
                payday=pago(r.choice([(15, 31), (10, 24), (5,), (1, 11, 21)]), r.choice([None, 1500, 4000]), None, r.choice([None, {"day": 5, "amount": 600}, {"day": 12, "amount": 90}, {"day": 8, "amount": 50}])),
                goals=[{"name": "Meta", "target": r.randrange(500, 20000), "saved": 0, "due": dia() + 60 * 86400000}] * r.randrange(0, 2),
                savePerPay=r.choice([None, {"kind": "amount", "value": 300}, {"kind": "percent", "value": 15}]),
                spending=r.choice([None, None, {"amount": 900, "from": ms(2027, 3, 8, 0), "until": None, "spent": sum(gastos)}]),
                movements=movs + [mov(ms(2027, 3, 8, 10), g, "Antojo") for g in gastos])


def test_mas_dinero_nunca_empeora_la_respuesta():
    orden = {"rojo": 0, "amarillo": 1, "verde": 2}
    for semilla in range(120):
        antes = None
        for disp in range(-500, 9000, 475):
            f = foto(azar(random.Random(semilla), disp))
            precio = 40000 + semilla * 1500
            d = D.primera_fecha(f, precio) if f.sueldo else None
            ahora = (para_hoy(f).puede, orden[D.alcanza(f, precio)[0]], -(d or date(2999, 1, 1)).toordinal())
            assert antes is None or all(a <= b for a, b in zip(antes, ahora)), (semilla, disp, antes, ahora)
            antes = ahora


def test_gastar_hoy_baja_lo_de_hoy_en_lo_gastado():
    for semilla in range(200):
        r = random.Random(1000 + semilla)
        disp, gasto = r.randrange(-300, 8000), r.randrange(1, 900)
        a = para_hoy(foto(azar(random.Random(semilla), disp)))
        b = para_hoy(foto(azar(random.Random(semilla), disp - gasto, (gasto,))))
        assert a.puede - b.puede == gasto * 100, semilla


def test_verde_nunca_deja_sin_pagar_ni_bajo_el_colchon():
    for semilla in range(150):
        f = foto(azar(random.Random(semilla), 3000))
        for precio in (10000, 90000, 250000):
            if D.alcanza(f, precio)[0] == "verde":
                assert min(v for _, v in f.curva(60, True)) >= precio


# ---------------------------------------------------------------- avisos

def test_aviso_de_un_cobro_que_no_alcanza():
    s = snap(400, subscriptions=[sub("Moto", 900, ms(2027, 3, 9))])
    (a,) = avisos(s, AHORA, {})
    assert a.urgente and a.texto == "Señor, mañana le cobran $900 de Moto y tendría $400: le faltan $500."
    assert avisos(s, AHORA, {a.clave: "2027-03-07"}) == []                       # ese ya se dijo
    assert avisos(s, AHORA, {"cobro:otro": "2027-03-08"}) == []                  # uno al día por tema
    (b,) = avisos(snap(1000, subscriptions=[sub("Moto", 900, ms(2027, 3, 10))]), AHORA, {})
    assert not b.urgente and b.texto.endswith("de Moto y le quedarían $100, menos que su colchón de $300.") and "pasado mañana" in b.texto
    assert avisos(snap(5000, subscriptions=[sub("Moto", 900, ms(2027, 3, 9))]), AHORA, {}) == []


def test_aviso_de_cobro_cuenta_el_pago_de_ese_dia():
    ahora = datetime(2027, 3, 14, 18)
    s = snap(400, ahora, subscriptions=[sub("Moto", 900, ms(2027, 3, 15))])
    assert avisos(s, ahora, {}) == []
    assert avisos({**s, "payday": pago(amount=200)}, ahora, {})[0].clave.startswith("cobro:2027-03-15")


def test_dia_de_pago_pregunta_cuanto_apartar_una_vez():
    ahora = datetime(2027, 3, 15, 18)
    s = snap(4500, ahora, savePerPay={"kind": "amount", "value": 500}, goals=[{"name": "Viaje", "target": 5000, "saved": 0, "due": None}])
    (a,) = avisos(s, ahora, {})
    assert a.texto == "Señor, hoy es día de pago. ¿Cuánto quiere apartar para ahorro? Propongo $500."
    assert "apartar_ahorro" in a.nota and "Viaje" in a.nota
    pagado = {**s, "payday": pago(next_=ms(2027, 3, 31)), "movements": [mov(ms(2027, 3, 15, 9), 4000, "Nómina", "ingreso", "salario")]}
    (b,) = avisos(pagado, ahora, {})
    assert "ya cayó su pago" in b.texto and b.clave == a.clave and avisos(pagado, ahora, {a.clave: "2027-03-14"}) == []
    aparto = {**pagado, "movements": pagado["movements"] + [mov(ms(2027, 3, 15, 10), 500, "Aporte a Viaje", "aporte_ahorro", "")]}
    assert avisos(aparto, ahora, {}) == []


def test_pregunta_por_una_suscripcion_al_mes_y_no_por_la_renta():
    s = snap(subscriptions=[sub("Renta", 3000, ms(2027, 3, 28)), sub("Pelis", 200, ms(2027, 3, 28)), sub("Música", 90, ms(2027, 3, 28)), sub("Nube", 1200, ms(2027, 9, 1), "yearly")], disponible=9000)
    (a,) = avisos(s, AHORA, {})
    assert a.texto == "Señor, Pelis le cuesta $200 al mes. ¿La sigue usando?" and "uso_de_suscripcion" in a.nota
    dichos = {a.clave: "2027-03-08"}
    assert avisos(s, AHORA + timedelta(hours=20), dichos) == []
    abril = datetime(2027, 4, 9, 18)
    s2 = {**s, "at": int(abril.timestamp() * 1000)}
    assert "Nube" in avisos(s2, abril, dichos)[0].texto
    assert "Música" in avisos(s2, abril, {**dichos, "usa:nube": "2027-03-09"})[0].texto


# ---------------------------------------------------------------- la copia, el reloj y las herramientas

class Telefono:
    """Contesta las órdenes de la cola como el teléfono; [apagado] = no contesta."""

    def __init__(self, ob, datos):
        self.ob, self.datos, self.apagado, self.pedidas, self.sigue = ob, datos, False, 0, True
        self.dichos = []
        self.hilo = threading.Thread(target=self._corre, daemon=True)
        self.hilo.start()

    def _corre(self):
        while self.sigue:
            if self.apagado:
                time.sleep(0.005)
                continue
            for c in self.ob.pop_all():
                if c["type"] == "abaco":
                    self.pedidas += 1
                    self.ob.report(c["id"], *(self.datos if isinstance(self.datos, tuple) else (True, json.dumps(self.datos))))
                elif c["type"] == "speak":
                    self.dichos.append(c["text"])
                else:
                    self.ob.report(c["id"], True, "ok")
            time.sleep(0.002)


@pytest.fixture
def mundo(tmp_path):
    class M:
        ahora, reloj = AHORA, 1000.0
    m = M()
    m.ob, m.store = Outbox(), Store(str(tmp_path / "a.db"))
    m.d = Dinero(m.ob, m.store, now=lambda: m.ahora, clock=lambda: m.reloj, wait=1.0)
    m.avisos = []
    m.d.avisa = lambda texto, nota: m.avisos.append((texto, nota)) or True
    m.tel = Telefono(m.ob, snap())
    yield m
    m.tel.sigue = False
    m.tel.hilo.join(1)


def test_la_copia_se_guarda_y_se_olvida_al_anotar(mundo):
    assert mundo.d.finanzas() == {"today": 242.85, "until": "2027-03-15", "line": "Hoy puedes gastar $242, hasta el lunes 15"}
    mundo.d.consulta("hoy")
    assert mundo.tel.pedidas == 1
    for cmd in ({"type": "abaco_add", "request": {"kind": "gasto"}}, {"type": "app_run", "app": "abaco", "tool": "registrar_gasto", "args": {}}, {"type": "abaco_undo"}):
        antes = mundo.tel.pedidas
        mundo.ob.wait(mundo.ob.push(cmd), 1)
        mundo.d.finanzas()
        assert mundo.tel.pedidas == antes + 1
    mundo.ob.wait(mundo.ob.push({"type": "app_run", "app": "filament", "tool": "x", "args": {}}), 1)
    mundo.reloj += D.CACHE - 1
    antes = mundo.tel.pedidas
    mundo.d.finanzas()
    assert mundo.tel.pedidas == antes
    mundo.reloj += 2
    mundo.d.finanzas()
    assert mundo.tel.pedidas == antes + 1


def test_una_copia_pedida_antes_del_gasto_no_se_queda_guardada():
    ob = Outbox()
    d = Dinero(ob, now=lambda: AHORA, wait=0.01)
    vieja = ob.push({"type": "abaco"})
    ob.push({"type": "abaco_add", "request": {"kind": "gasto"}})
    ob.report(vieja, True, json.dumps(snap()))
    assert d._snap is None


def test_finanzas_sin_numero_cierto_va_vacio(mundo):
    for datos in ((False, "apagada"), {**snap(), "v2": False}, {**snap(), "at": 5}, snap(payday=pago(configured=False)), (True, "no es json"), (True, "[]")):
        mundo.tel.datos = datos
        mundo.reloj += 10_000
        assert mundo.d.finanzas() == {}


def test_nunca_se_ensena_un_numero_negativo(mundo):
    mundo.tel.datos = snap(100)
    r = mundo.d.finanzas()
    assert r["today"] == 0 and r["line"].startswith("Hoy mejor no gastes")


class Agente:
    asked = False

    def __init__(self):
        self.notas = []

    def remember_turn(self, u, r):
        self.notas.append((u, r))

    def calls(self):
        return []


def test_ruta_finanzas_con_contrasena_y_sin_el_candado_del_hub(mundo):
    esperando, sigue = threading.Event(), threading.Event()

    class Lento(Agente):
        def handle(self, *a, **k):
            esperando.set()
            sigue.wait(5)
            return "ya"

    api = create_app(Lento(), None, ReplyGate(lambda c, t: None), mundo.ob, token="secreta-larga", store=mundo.store, dinero=mundo.d)
    c, h = TestClient(api), {"Authorization": "Bearer secreta-larga"}
    assert c.get("/finanzas").status_code == 401
    t = threading.Thread(target=lambda: c.post("/utterance", json={"text": "hola"}, headers=h))
    t.start()
    assert esperando.wait(3)
    empezo = time.monotonic()
    assert c.get("/finanzas", headers=h).json()["until"] == "2027-03-15"
    assert time.monotonic() - empezo < 2
    sigue.set()
    t.join(3)
    assert TestClient(create_app(Agente(), None, ReplyGate(lambda c, t: None), Outbox())).get("/finanzas").json() == {}


def test_avisa_se_calla_si_hay_una_pregunta_pendiente():
    ob, gate, ag = Outbox(), ReplyGate(lambda c, t: None), Agente()
    avisa = create_app(ag, None, gate, ob).state.avisa
    assert avisa("Señor, hoy es día de pago.", "(nota)") and ag.notas == [("(nota)", "Señor, hoy es día de pago.")]
    assert [c["text"] for c in ob.pop_all()] == ["Señor, hoy es día de pago."]
    gate.propose("¿Llamo a Beto?", lambda: "x")
    assert not avisa("otra", "(nota)") and ob.pop_all() == []


def test_puede_hablar():
    d = lambda *a: datetime(2027, 3, *a)
    assert [D.puede_hablar(x) for x in (d(8, 6, 59), d(8, 9), d(8, 16, 59), d(8, 17), d(8, 21, 59), d(8, 22), d(13, 9))] == [False, False, False, True, True, False, True]
    assert D.puede_hablar(d(8, 9), True) and not D.puede_hablar(d(8, 23), True)


def test_el_reloj_pide_pocas_copias_y_no_repite(mundo):
    mundo.tel.datos = snap(400, subscriptions=[sub("Moto", 900, ms(2027, 3, 9))])
    empieza = datetime(2027, 3, 8, 0, 0)
    for minuto in range(0, 24 * 60, 10):
        mundo.ahora, mundo.reloj = empieza + timedelta(minutes=minuto), mundo.reloj + 600
        mundo.tel.datos["at"] = int(mundo.ahora.timestamp() * 1000)
        mundo.d.tick()
    assert len(mundo.avisos) == 1 and "Moto" in mundo.avisos[0][0]     # urgente: se dijo a las 7, una vez
    assert mundo.tel.pedidas == 4


def test_lo_no_urgente_espera_a_salir_del_trabajo(mundo):
    mundo.tel.datos = snap(9000, subscriptions=[sub("Pelis", 200, ms(2027, 3, 28))], ahora=datetime(2027, 3, 8, 7))
    mundo.ahora = datetime(2027, 3, 8, 12, 5)
    assert not mundo.d.tick() and mundo.avisos == []
    mundo.ahora, mundo.reloj = datetime(2027, 3, 8, 17, 5), mundo.reloj + 20_000
    assert mundo.d.tick() and "Pelis" in mundo.avisos[0][0]


def test_con_el_telefono_apagado_no_se_atora(mundo):
    mundo.tel.apagado, mundo.d._wait = True, 0.01
    pedidos = []
    mundo.ob.oyentes.append(lambda cid, cmd, res: pedidos.append(cmd) if res is None else None)
    for _ in range(400):                                   # 400 vueltas de 30 s: más de tres horas
        mundo.reloj += 30
        assert not mundo.d.tick()
    assert len(pedidos) == D.FALLOS and not mundo.ob._q    # la orden sin acuse se retira: no sale tarde
    mundo.tel.apagado, mundo.ahora = False, datetime(2027, 3, 8, 20, 1)
    mundo.d._wait = 1.0
    mundo.tel.datos = snap(400, mundo.ahora, subscriptions=[sub("Moto", 900, ms(2027, 3, 9))])
    assert mundo.d.tick()


def test_al_anotar_el_sueldo_pregunta_sin_esperar_la_ronda(mundo):
    mundo.ahora = datetime(2027, 3, 15, 18)
    mundo.tel.datos = snap(400, mundo.ahora, payday=pago(next_=ms(2027, 3, 31)), movements=[mov(ms(2027, 3, 10), 5, "x", "ajuste")])
    assert not mundo.d.tick()
    mundo.tel.datos = snap(4400, mundo.ahora, payday=pago(next_=ms(2027, 3, 31)), movements=[mov(ms(2027, 3, 15, 17), 4000, "Nómina", "ingreso", "salario")])
    mundo.ob.wait(mundo.ob.push({"type": "abaco_add", "request": {"kind": "ingreso", "amount": 4000}}), 1)
    assert mundo.d.tick() and "¿Cuánto quiere apartar para ahorro?" in mundo.avisos[0][0]
    assert not mundo.d.tick()


def test_si_no_pudo_avisar_lo_intenta_luego(mundo):
    mundo.tel.datos = snap(400, subscriptions=[sub("Moto", 900, ms(2027, 3, 9))])
    dice, mundo.d.avisa = mundo.d.avisa, lambda *a: False
    assert not mundo.d.tick()
    mundo.d.avisa = dice
    assert not mundo.d.tick()
    mundo.reloj += 121
    assert mundo.d.tick()


def test_herramientas(mundo):
    dinero, uso = dinero_tools(mundo.d)
    assert (dinero.name, uso.name) == ("dinero", "uso_de_suscripcion") and len(dinero.description) < 330
    assert dinero.fn(consulta="hoy").startswith("Hoy puedes gastar $242")
    assert dinero.fn(consulta="me_alcanza", que="tenis", monto=9000).startswith("Semáforo rojo para tenis. No lo compres: cuesta $9,000 y tienes $2,000.")
    assert dinero.fn(consulta="cuando", monto=5000).startswith("Hoy no.")
    assert "Cobras los días 15 y último, $4,000 cada vez" in dinero.fn(consulta="resumen")
    assert "Falta el precio" in dinero.fn(consulta="cuando") and "no se entiende" in dinero.fn(consulta="me_alcanza", monto=-5)
    assert "AAAA-MM-DD" in dinero.fn(consulta="metas", fecha="mañana") and "Puedo contestar" in dinero.fn(consulta="paga")
    assert "ya no usa Pelis" in uso.fn("Pelis", False) and "pausar_suscripcion" in uso.fn("Pelis", False)
    assert avisos(snap(subscriptions=[sub("Pelis", 200, ms(2027, 3, 28))]), AHORA, mundo.d._dichos()) == []


def test_main_conecta_la_ruta_y_las_herramientas(monkeypatch, tmp_path):
    from aurora.main import build_app
    monkeypatch.setenv("AURORA_TOKEN", "contrasena-larga")
    monkeypatch.setenv("ANTHROPIC_API_KEY", "sk-test")
    monkeypatch.setenv("GOOGLE_TOKEN_FILE", str(tmp_path / "nope.json"))
    monkeypatch.setattr(Dinero, "finanzas", lambda self: {"line": "conectada" if self.avisa else "sin avisos"})
    c = TestClient(build_app(str(tmp_path / "a.db")), client=("192.168.1.20", 50000))
    assert c.get("/finanzas", headers={"Authorization": "Bearer contrasena-larga"}).json() == {"line": "conectada"}
    from aurora.api import READ_ONLY
    from aurora.prompts import SYSTEM
    assert "dinero" in READ_ONLY and "uso_de_suscripcion" not in READ_ONLY and "herramienta dinero" in SYSTEM
