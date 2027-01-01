"""0.34: la «mente financiera». Con la copia de Ábaco (contrato v2) contesta cuánto se puede gastar hoy, si alcanza para algo, cuándo
comprarlo y cuánto apartar para una meta. Las cuentas las hace este código, en centavos enteros; el modelo solo las dice.

Aurora nunca mueve dinero: Ábaco guarda y enseña, aquí solo se lee y se calcula. Si falta un dato se pide ese dato y no se da ningún número.

Reglas de la cuenta:
- libre = disponible − colchón − cobros antes del siguiente ingreso − lo que toca ahorrar de esta quincena y todavía no se aparta.
  Lo que se cobra el mismo día del pago sale de ese pago, igual que en Ábaco.
- lo del día sale de lo que había al amanecer: gastar X hoy baja lo de hoy en X, no lo reparte entre los días que faltan.
- si antes de la quincena llega un ingreso extra chico, no invita a gastarse todo antes: manda el tramo más apretado.
- ahorro de la quincena: lo configurado o lo que piden las metas con fecha que sí caben, lo que sea mayor.

Primero va lo puro (Foto y las consultas) y al final [Dinero], que pide la copia al teléfono, la guarda un rato y da los avisos.
"""
import calendar
import json
import threading
import time
from dataclasses import dataclass, field
from datetime import date, datetime, timedelta
from decimal import ROUND_HALF_UP, Decimal, InvalidOperation
from fractions import Fraction
from typing import Callable

from .finance import STALE_AFTER, _when
from .similar import palabras
from .tools import Tool
from .when import DIAS, fecha as fecha_larga

COLCHON = 300_00          # si Ábaco no dice otro
MES = 183                 # «¿cuándo lo compro?» mira unos seis meses
DESPUES = 60              # tras una compra, los cobros de los siguientes 60 días también deben salir
TOPE = 10_000_000_00      # un precio mayor casi seguro es un error al dictar (el mismo tope de Ábaco)
UN_DIA = timedelta(days=1)
GUARDA = "usar_app con app=abaco, herramienta={h}, datos={d}"
# palabras que no distinguen un cobro de otro («Préstamo moto» y «Moto» son el mismo)
COMUNES = frozenset({"pago", "prestamo", "mensualidad", "suscripcion", "tarjeta", "abono", "cuota", "deuda"})
# pagos fijos de los que no tiene caso preguntar «¿la sigue usando?»
NECESARIOS = frozenset("""renta luz agua gas internet telefono celular casa hipoteca moto carro coche auto seguro colegiatura escuela predial
    prestamo credito mensualidad mantenimiento guarderia pension tanda terreno banco""".split())


# ---------------------------------------------------------------- montos y fechas

def centavos(v) -> int | None:
    """Pesos (texto o número) a centavos enteros; None si no es un monto."""
    if v is None or isinstance(v, bool):
        return None
    try:
        d = Decimal(str(v).replace("$", "").replace(",", "").strip())
        return int((d * 100).to_integral_value(ROUND_HALF_UP)) if d.is_finite() and abs(d) < 10**12 else None
    except (InvalidOperation, ValueError):
        return None


def pesos(c: int) -> str:
    """«$1,200» o «$85.50»; sin centavos si son cero."""
    entero, resto = divmod(abs(c), 100)
    return f"{'-' if c < 0 else ''}${entero:,}" + (f".{resto:02d}" if resto else "")


def _abajo(c: int) -> int:
    """A pesos cerrados hacia abajo: lo que se dice nunca es más de lo que hay."""
    return c // 100 * 100 if c >= 100 else c


def _arriba(c: int, partes: int) -> int:
    """Lo que toca de cada parte, a pesos cerrados hacia arriba: así sí se junta."""
    return -(-c // (partes * 100)) * 100


def en_mes(anio: int, mes: int, dia: int) -> date:
    """Ese día del mes o, si el mes es más corto, su último día."""
    return date(anio, mes, min(dia, calendar.monthrange(anio, mes)[1]))


def _mas_meses(d: date, n: int, dia: int) -> date:
    m = d.year * 12 + d.month - 1 + n
    return en_mes(m // 12, m % 12 + 1, dia)


def _dia(ms) -> date | None:
    try:
        return _when(ms).date() if ms and not isinstance(ms, bool) else None
    except (TypeError, ValueError, OverflowError, OSError):
        return None


def decir_dia(d: date, hoy: date) -> str:
    """«hoy», «mañana», «el jueves 14» o, si está lejos, «el jueves 14 de enero»."""
    n = (d - hoy).days
    return "hoy" if n == 0 else "mañana" if n == 1 else f"el {DIAS[d.weekday()]} {d.day}" if 0 < n <= 20 else f"el {fecha_larga(d)}" + (f" de {d.year}" if d.year != hoy.year and n > 60 else "")


def _al(d: date, hoy: date) -> str:
    """«de aquí al jueves 14», «de aquí a mañana»."""
    dicho = decir_dia(d, hoy)
    return "al" + dicho[2:] if dicho.startswith("el ") else "a " + dicho


def _claves(nombre: str) -> frozenset[str]:
    return palabras(nombre) - COMUNES


def _mismo(a: str, b: str) -> bool:
    """¿Nombran el mismo cobro? Un nombre contiene al otro."""
    x, y = _claves(a), _claves(b)
    return (x <= y or y <= x) if x and y else a.strip().casefold() == b.strip().casefold()


# ---------------------------------------------------------------- la copia, ya entendida

@dataclass(frozen=True)
class Cobro:
    dia: date
    nombre: str
    monto: int
    de: str          # suscripcion, deuda, meses o tarjeta


@dataclass(frozen=True)
class Ingreso:
    dia: date
    monto: int | None    # None: no se sabe de cuánto
    pago: bool           # True: la quincena; False: el ingreso extra


@dataclass
class Foto:
    """La copia de Ábaco leída una vez. Lo que venga mal formado se salta; lo que falte queda en None."""
    snap: dict
    ahora: datetime
    hoy: date = field(init=False)

    def __post_init__(self):
        s, self.hoy = self.snap, self.ahora.date()
        t = s.get("totals") if isinstance(s.get("totals"), dict) else {}
        cuentas = self._lista("accounts")
        self.tarjetas = {str(c.get("name", "")).casefold() for c in self._lista("cards")}
        self.disponible = centavos(t.get("available"))   # Ábaco ya deja fuera el crédito, las cuentas de ahorro y lo apartado en metas
        if self.disponible is None and cuentas:
            self.disponible = sum(centavos(a.get("balance")) or 0 for a in cuentas if str(a.get("type", "")).lower() not in ("ahorro", "crédito", "credito", "credit"))
        c = centavos(s.get("cushion"))
        self.colchon = COLCHON if c is None or c < 0 else c
        self.movs = sorted((m for m in map(self._mov, self._lista("movements")) if m), key=lambda m: m["dia"])
        self._pagos()
        self._cobros()
        self._ahorro()

    def _lista(self, clave: str) -> list[dict]:
        v = self.snap.get(clave)
        return [x for x in v if isinstance(x, dict)] if isinstance(v, list) else []

    @staticmethod
    def _mov(m: dict) -> dict | None:
        dia, monto = _dia(m.get("at")), centavos(m.get("amount"))
        if dia is None or monto is None:
            return None
        return {"dia": dia, "at": _when(m["at"]), "monto": abs(monto), "tipo": str(m.get("type") or ""), "entra": m.get("direction") == "in",
                "que": str(m.get("description") or ""), "cat": str(m.get("category") or "").lower(), "cuenta": str(m.get("account") or "")}

    # ---- ingresos

    def _pagos(self) -> None:
        p = self.snap.get("payday") if isinstance(self.snap.get("payday"), dict) else {}
        dias = p.get("days") if isinstance(p.get("days"), list) else []
        self.dias = sorted({d for d in dias if isinstance(d, int) and not isinstance(d, bool) and 1 <= d <= 31}) if p.get("configured") else []
        self.sueldo = centavos(p.get("amount")) or None
        x = p.get("extra") if isinstance(p.get("extra"), dict) else {}
        dia, monto = x.get("day"), centavos(x.get("amount"))
        self.extra = (dia, monto) if isinstance(dia, int) and 1 <= dia <= 31 and monto and monto > 0 else None
        hoy, sig = self.hoy, _dia(p.get("next"))
        self.pago_falta: date | None = None   # un pago de hace poco que no se ve anotado
        self.pago_hoy = False                 # hoy toca y todavía no se anota
        self.adelantado: date | None = None   # el siguiente pago ya se anotó antes de su día
        self.ultimo_pago = self.inicio = hoy   # inicio: desde cuándo cuenta lo apartado de esta quincena
        if not self.dias:
            return
        toca_hoy = hoy in self._fechas(self.dias, hoy, hoy)
        self.pago_hoy = toca_hoy and not self._sueldo_entre(hoy, hoy) and self._antes_de(hoy) is None and (sig is None or sig <= hoy)
        antes = self._fechas(self.dias, hoy - timedelta(days=62), hoy if toca_hoy and not self.pago_hoy else hoy - UN_DIA)
        self.ultimo_pago = antes[-1]
        self.inicio = self._antes_de(self.ultimo_pago) or self.ultimo_pago
        if 0 < (hoy - self.ultimo_pago).days <= 3 and not self._sueldo_entre(self.inicio, hoy) \
                and not any(m["tipo"] == "ajuste" and m["dia"] >= self.ultimo_pago for m in self.movs):   # quien corrige el saldo a mano ya lo contó
            self.pago_falta = self.ultimo_pago
        sigue = self._fechas(self.dias, hoy + UN_DIA, hoy + timedelta(days=62))[0]
        ya = self._antes_de(sigue)
        if ya and not self.pago_hoy and self.ultimo_pago < sigue - timedelta(days=3):
            self.adelantado, self.ultimo_pago, self.inicio = sigue, ya, ya

    def _antes_de(self, pago: date) -> date | None:
        """Si ese pago se anotó como salario hasta tres días antes (p. ej. el viernes, porque caía en domingo), qué día."""
        return next((m["dia"] for m in self.movs if m["entra"] and m["cat"] == "salario" and pago - timedelta(days=3) <= m["dia"] < pago), None)

    @staticmethod
    def _fechas(dias, desde: date, hasta: date) -> list[date]:
        """Las fechas de esos días del mes entre [desde] y [hasta], los dos incluidos."""
        out, y, m = set(), desde.year, desde.month
        while (y, m) <= (hasta.year, hasta.month):
            out |= {en_mes(y, m, d) for d in dias}
            y, m = (y + 1, 1) if m == 12 else (y, m + 1)
        return sorted(d for d in out if desde <= d <= hasta)

    def _sueldo_entre(self, a: date, b: date) -> bool:
        """¿Hay un ingreso que parece el sueldo? Lo marcado como salario o de al menos la mitad del pago (la regla de Ábaco)."""
        return any(m["entra"] and a <= m["dia"] <= b and (m["cat"] == "salario" or (m["cat"] != "extra" and self.sueldo and m["monto"] * 2 >= self.sueldo)) for m in self.movs)

    def ingresos(self, hasta: date) -> list[Ingreso]:
        """Lo que falta por llegar de hoy a [hasta], en orden."""
        pagos = [d for d in self._fechas(self.dias, self.hoy, hasta) if d != self.adelantado and (d > self.hoy or self.pago_hoy)] if self.dias else []
        out = [Ingreso(d, self.sueldo, True) for d in pagos]
        if self.extra:
            dia, monto = self.extra
            llego = any(m["entra"] and m["dia"] == self.hoy and (m["cat"] == "extra" or (m["cat"] != "salario" and m["monto"] * 2 >= monto)) for m in self.movs)
            out += [Ingreso(d, monto, False) for d in self._fechas([dia], self.hoy, hasta) if d > self.hoy or not llego]
        return sorted(out, key=lambda i: (i.dia, not i.pago))

    # ---- cobros

    def _cobros(self) -> None:
        self.sin_fecha: list[tuple[str, int]] = []   # se debe, pero Ábaco no sabe qué día: se dice, no se inventa
        hoy, usados = self.hoy, set()
        self._series: list[tuple[str, str, int, date, object, int | None]] = []   # de, nombre, monto, primera, paso, cuánto se debe
        for s in self._lista("subscriptions"):
            nombre, monto, sig = str(s.get("name") or "algo"), centavos(s.get("amount")) or 0, _dia(s.get("next"))
            if monto <= 0:
                continue
            if sig is None:
                self.sin_fecha.append((nombre, monto))
                continue
            paso, ancla = s.get("every"), sig.day
            if sig <= hoy + timedelta(days=2):   # ya lo pagó y lo anotó como gasto: no se descuenta otra vez
                pagado = next((i for i, m in enumerate(self.movs) if i not in usados and m["tipo"] == "gasto" and m["dia"] >= sig - timedelta(days=3)
                               and _mismo(m["que"], nombre) and abs(m["monto"] - monto) * 5 <= monto), None)
                if pagado is not None:
                    usados.add(pagado)
                    sig = self._sigue(sig, paso, ancla)
            self._series.append(("suscripcion", nombre, monto, sig, (paso, ancla), None))
        self.gastos_fijos = usados
        for l in self._lista("loans"):
            debe, pago, sig = centavos(l.get("owed")) or 0, centavos(l.get("payment")) or 0, _dia(l.get("next"))
            if debe <= 0:
                continue
            nombre = str(l.get("name") or "préstamo")
            if sig is None:
                self.sin_fecha.append((nombre, min(pago, debe) or debe))
            else:
                self._series.append(("deuda", nombre, pago or debe, sig, ("monthly", sig.day), debe))
        limite = {str(c.get("name", "")).casefold(): centavos(c.get("owed")) or 0 for c in self._lista("cards")}
        for u in self._lista("upcoming"):   # la copia solo trae la siguiente mensualidad: se repite mientras se deba en esa tarjeta
            monto, dia, tarjeta = centavos(u.get("amount")) or 0, _dia(u.get("due")), str(u.get("card") or "").casefold()
            if monto > 0 and dia is not None:
                self._series.append(("meses", str(u.get("concept") or "compra a meses"), monto, dia, ("monthly", dia.day), max(limite.get(tarjeta, 0), monto)))
        for c in self._lista("cards"):   # hoy Ábaco no manda la fecha de la tarjeta; si un día la manda, cuenta como cobro
            debe, dia = centavos(c.get("owed")) or 0, _dia(c.get("next") or c.get("due"))
            if debe <= 0:
                continue
            nombre = str(c.get("name") or "tarjeta")
            if dia is not None:
                self._series.append(("tarjeta", nombre, min(centavos(c.get("payment")) or debe, debe), dia, ("monthly", dia.day), debe))
            elif not any(str(u.get("card") or "").casefold() == nombre.casefold() for u in self._lista("upcoming")):
                self.sin_fecha.append((nombre, debe))

    def _sigue(self, d: date, paso, ancla: int) -> date:
        if paso == "weekly" or paso == "biweekly":
            return d + timedelta(days=7 if paso == "weekly" else 14)
        if paso == "yearly":
            return en_mes(d.year + 1, d.month, ancla)
        if paso == "payday" and self.dias:
            return self._fechas(self.dias, d + UN_DIA, d + timedelta(days=62))[0]
        if paso == "payday":
            return d + timedelta(days=14)
        return _mas_meses(d, 1, ancla)

    def cobros(self, hasta: date) -> list[Cobro]:
        """Todo lo que se cobra de hoy a [hasta] (incluido). Lo vencido cuenta hoy. Un cobro que viene en dos listas sale una vez;
        dos iguales en la misma lista son dos."""
        out: list[Cobro] = []
        for de in ("suscripcion", "deuda", "tarjeta", "meses"):
            otros, nuevos = list(out), []
            for tipo, nombre, monto, dia, (paso, ancla), debe in self._series:
                # 0.35: una suscripción con fecha de hace meses es una fecha vieja, no varios cobros juntos: cuenta una vez hoy
                while tipo == de and debe is None and (sigue := self._sigue(dia, paso, ancla)) <= self.hoy:
                    dia = sigue
                while tipo == de and dia <= hasta and (debe is None or debe > 0):
                    m = monto if debe is None else min(monto, debe)
                    c = Cobro(max(dia, self.hoy), nombre, m, de)
                    doble = next((o for o in otros if o.monto == m and abs((o.dia - c.dia).days) <= 1 and _mismo(o.nombre, nombre)), None)
                    if doble is None:
                        nuevos.append(c)
                    else:
                        otros.remove(doble)
                    debe = None if debe is None else debe - m
                    dia = self._sigue(dia, paso, ancla)
            out += nuevos
        return sorted(out, key=lambda c: (c.dia, -c.monto, c.nombre))

    # ---- gastos

    def gastado_hoy(self) -> int:
        """Lo gastado hoy de las cuentas, sin los cobros fijos que ya se descontaron."""
        return sum(m["monto"] for i, m in enumerate(self.movs) if m["dia"] == self.hoy and m["tipo"] == "gasto" and i not in self.gastos_fijos
                   and m["cuenta"] and m["cuenta"].casefold() not in self.tarjetas)

    def al_dia(self) -> int | None:
        """Lo que gasta normalmente en un día: la mediana de las últimas semanas completas (una compra grande suelta no la mueve).
        None con menos de dos semanas anotadas."""
        if not self.movs:
            return None
        semanas = min(4, (self.hoy - self.movs[0]["dia"]).days // 7)
        if semanas < 2:
            return None
        fijos = [n for _, n, *_ in self._series]
        tot = [0] * semanas
        for m in self.movs:
            k = ((self.hoy - m["dia"]).days - 1) // 7
            if m["tipo"] == "gasto" and m["dia"] < self.hoy and k < semanas and not any(_mismo(m["que"], f) for f in fijos):
                tot[k] += m["monto"]
        tot.sort()
        medio = (tot[(semanas - 1) // 2] + tot[semanas // 2]) // 2
        return medio // 7

    def asignado(self) -> dict | None:
        """El «dinero para gastar» que la persona se puso en Ábaco, si sigue vigente: {queda, hasta, hoy}."""
        s = self.snap.get("spending")
        if not isinstance(s, dict) or not (total := centavos(s.get("amount"))):
            return None
        desde, hasta = _when(s.get("from") or 0), _dia(s.get("until"))
        if desde > self.ahora or (hasta and hasta < self.hoy):
            return None
        hoy = sum(m["monto"] for m in self.movs if m["tipo"] == "gasto" and m["dia"] == self.hoy and m["at"] >= desde)
        return {"queda": total - (centavos(s.get("spent")) or 0), "hasta": hasta, "hoy": hoy}

    # ---- ahorro de cada pago

    def _ahorro(self) -> None:
        s = self.snap.get("savePerPay") if isinstance(self.snap.get("savePerPay"), dict) else {}
        v = centavos(s.get("value")) or 0
        fijo = v if s.get("kind") == "amount" else (self.sueldo or 0) * v // 10000 if s.get("kind") == "percent" else 0
        aportes = [m for m in self.movs if m["tipo"] in ("aporte_ahorro", "ahorro") and m["dia"] >= self.inicio] if self.dias else []
        self.apartado = sum(m["monto"] for m in aportes)
        self.metas = []
        for g in self._lista("goals"):
            total, lleva, nombre = centavos(g.get("target")) or 0, centavos(g.get("saved")) or 0, str(g.get("name") or "meta")
            if total <= 0:
                continue
            puesto = sum(m["monto"] for m in aportes if m["que"].casefold().split(" ", 2)[-1].strip() == nombre.casefold() or m["que"].casefold().endswith(": " + nombre.casefold()))
            meta = {"nombre": nombre, "total": total, "lleva": lleva, "falta": max(0, total - lleva), "para": _dia(g.get("due")), "pide": None}
            if meta["falta"] and meta["para"] and meta["para"] > self.hoy and self.dias:
                n = 1 + sum(1 for i in self.ingresos(meta["para"] - UN_DIA) if i.pago)   # este periodo y los pagos de antes de la fecha
                meta["pide"] = _arriba(meta["falta"] + puesto, n)
            self.metas.append(meta)
        self.margen = self._margen()
        piden = 0
        for m in sorted((m for m in self.metas if m["pide"]), key=lambda m: m["para"]):
            m["cabe"] = self.margen is not None and piden + m["pide"] <= self.margen
            piden += m["pide"] if m["cabe"] else 0
        self.ahorro_fijo, self.ahorro = fijo, max(fijo, piden) if self.dias else 0
        self.reserva = max(0, self.ahorro - self.apartado)   # lo que falta apartar de la quincena que ya llegó

    def _margen(self) -> int | None:
        """Lo que sobra en promedio de cada pago tras los cobros y el gasto de costumbre. None sin sueldo o sin fechas."""
        if not self.dias or not self.sueldo:
            return None
        veces = {"weekly": 52, "biweekly": 26, "yearly": 1, "payday": 12 * len(self.dias)}
        sale = sum(monto * veces.get(paso, 12) for _, _, monto, _, (paso, _), _ in self._series) + (self.al_dia() or 0) * 365
        entra = (self.sueldo * len(self.dias) + (self.extra[1] if self.extra else 0)) * 12
        return (entra - sale) // (12 * len(self.dias))

    # ---- cuentas que usan todas las consultas

    @property
    def libre_ya(self) -> int:
        """Disponible menos colchón y menos lo que falta apartar, sin ver todavía los cobros."""
        return self.disponible - self.colchon - self.reserva

    def tramos(self) -> list[tuple[int, int, date, int]]:
        """(dinero de aquí a esa fecha, días, fecha, gastado hoy) hasta cada ingreso y hasta la próxima quincena."""
        lista = self.ingresos(self.hoy + timedelta(days=62))
        fin = next(i.dia for i in lista if i.pago and i.dia > self.hoy)
        cobros, out, gastado = self.cobros(fin), [], self.gastado_hoy()
        for d in sorted({i.dia for i in lista if i.dia <= fin}):
            antes = [i for i in lista if i.dia < d]
            if any(i.monto is None for i in antes):   # sin saber de cuánto es el pago no se puede ver más allá
                break
            dinero = self.libre_ya + sum(i.monto - (self.ahorro if i.pago else 0) for i in antes) - sum(c.monto for c in cobros if c.dia < d)
            out.append((dinero, max(1, (d - self.hoy).days), d, gastado))
        a = self.asignado()
        if a:
            hasta = a["hasta"]
            out.append((a["queda"], (hasta - self.hoy).days + 1 if hasta else max(1, (fin - self.hoy).days), hasta or fin, a["hoy"]))
        return out

    def curva(self, dias: int, ahorrando: bool) -> list[tuple[date, int]]:
        """El dinero por encima del colchón: ahora mismo y al cerrar cada día (primero entra lo que llega, luego se cobra). Se detiene en el
        primer pago del que no se sabe el monto."""
        v = self.libre_ya if ahorrando else self.disponible - self.colchon
        fin = self.hoy + timedelta(days=dias)
        entra: dict[date, list[Ingreso]] = {}
        for i in self.ingresos(fin):
            entra.setdefault(i.dia, []).append(i)
        sale: dict[date, int] = {}
        for c in self.cobros(fin):
            sale[c.dia] = sale.get(c.dia, 0) + c.monto
        out, d = [(self.hoy, v)], self.hoy
        while d <= fin:
            llega = entra.get(d, [])
            if any(i.monto is None for i in llega):
                break
            v += sum(i.monto - (self.ahorro if i.pago and ahorrando else 0) for i in llega) - sale.get(d, 0)
            out.append((d, v))
            d += UN_DIA
        return out


def lee(snap, ahora: datetime) -> tuple[Foto | None, str]:
    """La copia entendida, o (None, por qué no se puede, listo para decir)."""
    if not isinstance(snap, dict) or snap.get("v") != 1:
        return None, "No pude leer la copia de Ábaco. No des ningún número."
    if not snap.get("v2"):
        return None, "Tu Ábaco todavía no comparte días de pago ni suscripciones: actualiza Ábaco y ábrela una vez. Sin eso no hay cuenta; no des ningún número."
    at = _dia(snap.get("at"))
    if at is None or ahora - _when(snap["at"]) > STALE_AFTER:
        return None, ("La copia de Ábaco es vieja" + (f" (del {at.day}/{at.month})" if at else "") + ": pídele que abra Ábaco un momento y repite. No des ningún número.")
    f = Foto(snap, ahora)
    return (f, "") if f.disponible is not None else (None, "La copia de Ábaco no trae cuánto dinero hay. No des ningún número.")


def falta(f: Foto, sueldo: bool = False) -> str:
    """Lo primero que falta para contestar (una cosa a la vez), o «»."""
    if not f.dias:
        return ("Falta un dato, no des ningún número. Pregúntale solo: ¿Qué días del mes le pagan? Al contestar guárdalo con "
                + GUARDA.format(h="configurar_finanzas", d="{dias_de_pago}") + " y repite la consulta.")
    if sueldo and not f.sueldo:
        return ("Falta un dato, no des ningún número. Pregúntale solo: ¿De cuánto es cada pago? Al contestar guárdalo con "
                + GUARDA.format(h="configurar_finanzas", d="{monto_de_pago}") + " y repite la consulta.")
    return ""


# ---------------------------------------------------------------- las consultas (puras)

@dataclass(frozen=True)
class Hoy:
    puede: int           # centavos para hoy; negativo: ya se pasó
    diario: int          # lo que tocaba hoy
    manana: int | None   # al día desde mañana, si hoy no gasta más
    hasta: date
    dinero: int          # todo lo libre del tramo, ya sin lo gastado hoy
    linea: str


def _ritmo(f: Foto, menos: int = 0) -> Fraction:
    """Lo que queda al día si ahora mismo salen [menos] centavos."""
    return min(Fraction(dinero - menos, dias) for dinero, dias, _, _ in f.tramos())


def para_hoy(f: Foto) -> Hoy:
    """Cuánto se puede gastar hoy. Necesita días de pago (ver [falta])."""
    tramos = f.tramos()
    puede, dinero, dias, hasta, gastado = min(((d + g) // n - g, d, n, h, g) for d, n, h, g in tramos)
    manana = min((d // (n - 1) for d, n, _, _ in tramos if n > 1), default=None)
    dicho, a = decir_dia(hasta, f.hoy), f.asignado()
    if dinero < 0 and a and a["queda"] == dinero:
        linea = f"Hoy mejor no gastes: te pasaste {pesos(-dinero)} de lo que te diste para gastar"
    elif dinero < 0 <= dinero + f.reserva:
        linea = f"Hoy no queda nada libre si apartas tu ahorro, hasta {dicho}"
    elif dinero < 0:
        linea = f"Hoy mejor no gastes: te faltan {pesos(-dinero)} para " + ("tu colchón" if hasta == f.hoy else f"cubrir lo de aquí {_al(hasta, f.hoy)}")
    elif puede <= 0 and not gastado:
        linea = f"Hoy no queda nada libre, hasta {dicho}"
    elif puede <= 0:
        linea = "Por hoy ya gastaste lo que tocaba" + (f"; desde mañana, {pesos(_abajo(max(0, manana)))} al día, hasta {dicho}" if manana is not None and dias > 1 else "")
    elif hasta == f.hoy:
        linea = f"Hoy puedes gastar {pesos(_abajo(puede))}" + (" antes de que caiga tu pago" if f.pago_hoy else "")
    else:
        linea = f"Hoy puedes gastar {pesos(_abajo(puede))}, hasta {dicho}"
    if f.pago_falta:
        linea = f"No veo anotado tu pago del {f.pago_falta.day}. Sin él: {linea[:1].lower()}{linea[1:]}"
    return Hoy(puede, puede + gastado, manana, hasta, dinero, linea)


def _y(partes: list[str]) -> str:
    return ", ".join(partes[:-1]) + " y " + partes[-1] if len(partes) > 1 else "".join(partes)


def _nombres(cobros: list[Cobro]) -> str:
    vistos = list(dict.fromkeys(c.nombre for c in sorted(cobros, key=lambda c: -c.monto)))
    return _y(vistos[:3]) + (" y otros" if len(vistos) > 3 else "")


def _razon(f: Foto, hasta: date) -> str:
    cobros = [c for c in f.cobros(hasta) if c.dia < hasta]
    p = [f"{pesos(f.colchon)} de colchón"] if f.colchon else []
    if cobros:
        p.append(f"{pesos(sum(c.monto for c in cobros))} que te cobran antes ({_nombres(cobros)})")
    if f.reserva:
        p.append(f"{pesos(f.reserva)} de ahorro")
    llega = sum(i.monto or 0 for i in f.ingresos(hasta) if i.dia < hasta)
    return f"Tienes {pesos(f.disponible)}" + (f"; quité {_y(p)}" if p else "") + (f"; conté {pesos(llega)} que te llegan antes" if llega else "") + "."


def _sin_fecha(f: Foto) -> str:
    return "" if not f.sin_fecha else " No conté " + _y([f"{pesos(m)} de {n}" for n, m in f.sin_fecha[:3]]) + ": Ábaco no sabe qué día se paga."


def hoy(f: Foto) -> str:
    if aviso := falta(f):
        return aviso
    h = para_hoy(f)
    out = h.linea + ". " + _razon(f, h.hasta)
    if h.puede < h.diario and h.puede > 0:
        out += f" Ya descontado lo que gastaste hoy, {pesos(h.diario - h.puede)}."
    if h.dinero < 0 and f.reserva and h.dinero + f.reserva > 0:
        out += f" Sin apartarlo quedarían {pesos(h.dinero + f.reserva)}."
    out += _sin_fecha(f)
    if not f.sueldo:
        out += " Para decirte cuándo comprar algo me falta saber de cuánto es cada pago: pregúntaselo si viene al caso."
    return out


def _corto(f: Foto, monto: int) -> str:
    """Por qué no: «te quedarían $Z y el jueves te cobran $W de Moto»."""
    queda = f.disponible - monto
    if queda < 0:
        return f"cuesta {pesos(monto)} y tienes {pesos(f.disponible)}"
    antes = f"te quedarían {pesos(queda)}"
    mal = next((d for i, (d, v) in enumerate(f.curva(DESPUES, False)) if i > 0 and v < monto), None)
    if mal is None or queda < f.colchon:
        prox = next(iter(f.cobros(f.hoy + timedelta(days=DESPUES))), None)
        fin = next((i.dia for i in f.ingresos(f.hoy + timedelta(days=62))), None)
        cobra = f" y {decir_dia(prox.dia, f.hoy)} te cobran {pesos(prox.monto)} de {prox.nombre}" if prox and (fin is None or prox.dia < fin) else ""
        return antes + (cobra or f", menos que tu colchón de {pesos(f.colchon)}")
    cobros, llega = f.cobros(mal), f.ingresos(mal)
    total = sum(c.monto for c in cobros)
    if not llega and len({c.dia for c in cobros}) == 1:
        return f"{antes} y {decir_dia(mal, f.hoy)} te cobran {pesos(total)} de {_nombres(cobros)}"
    aun = ", aun con lo que te llega," if llega else ""
    return f"{antes} y{aun} de aquí {_al(mal, f.hoy)} te cobran {pesos(total)} ({_nombres(cobros)})"


def alcanza(f: Foto, monto: int) -> tuple[str, str]:
    """(«verde», «amarillo» o «rojo», por qué). Más dinero nunca empeora el color."""
    sin_ahorrar = f.curva(DESPUES, False)
    peor, peor_ahorrando = min(v for _, v in sin_ahorrar), min(v for _, v in f.curva(DESPUES, True))
    if peor < monto:
        if mal := next(((d, v) for d, v in sin_ahorrar if v < 0), None):
            return "rojo", f"No lo compres: aun sin eso, {decir_dia(mal[0], f.hoy)} te faltarían {pesos(-mal[1])} para tus cobros y tu colchón"
        return "rojo", "No lo compres: " + _corto(f, monto)
    if peor_ahorrando < monto:
        return "amarillo", f"Alcanza, pero solo si no apartas tu ahorro de {pesos(f.ahorro)} por pago; mejor espera"
    h, queda, normal = para_hoy(f), _ritmo(f, monto), f.al_dia()
    a, fin = f.asignado(), decir_dia(h.hasta, f.hoy)
    resto = pesos(_abajo(max(0, int(queda // 1))))
    if a and a["queda"] < monto:
        return "amarillo", f"Alcanza, pero te pasas de lo que te diste para gastar: te quedan {pesos(max(0, a['queda']))}"
    if monto <= h.puede or queda >= (normal if normal else _ritmo(f) / 2):
        return "verde", (f"Sí te alcanza: te quedarían {resto} al día hasta {fin}" if h.hasta != f.hoy else f"Sí te alcanza: te quedarían {pesos(f.disponible - monto)}") + ", con cobros, colchón y ahorro cubiertos"
    return "amarillo", f"Alcanza justo: te quedarían {resto} al día hasta {fin}" + (f" y normalmente gastas {pesos(_abajo(normal))}" if normal else "")


def primera_fecha(f: Foto, monto: int) -> date | None:
    """El primer día en que se puede comprar sin tocar colchón, cobros ni ahorro, contando el gasto de costumbre. Hoy, si hoy sale verde."""
    if alcanza(f, monto)[0] == "verde":
        return f.hoy
    v = [x for _, x in f.curva(MES + DESPUES, True)][1:]   # v[k]: al cerrar el día k
    diario = f.al_dia() or 0
    llega = f.ingresos(f.hoy + timedelta(days=MES + DESPUES))
    pagos = [(i.dia - f.hoy).days for i in llega if i.pago]
    for k in range(max(1, (llega[0].dia - f.hoy).days), MES + 1):   # antes de que entre dinero no mejora nada
        ventana = v[k:k + DESPUES + 1]
        sig = next((p for p in pagos if p > k), k + 1)
        if min(ventana) - diario * k >= monto and all(v[j] - diario * j >= monto for j in range(k, min(sig, len(v)))):
            return f.hoy + timedelta(days=k)
    return None


def _espera(f: Foto, monto: int) -> str:
    """Cuándo sí, o cuánto apartar si así como va no alcanza."""
    if not f.sueldo:
        return " Para decirte cuándo, pregúntale de cuánto es cada pago y guárdalo con " + GUARDA.format(h="configurar_finanzas", d="{monto_de_pago}") + "."
    d = primera_fecha(f, monto)
    if d is not None:
        extra = "" if f.al_dia() else ", sin contar tus gastos de diario porque todavía no hay dos semanas anotadas"
        return f" Lo puedes comprar {decir_dia(d, f.hoy)} sin tocar colchón ni ahorro{extra}."
    n = sum(1 for i in f.ingresos(f.hoy + timedelta(days=MES)) if i.pago)
    cada = _arriba(monto, n)
    sobra = max(0, f.margen or 0)
    return (f" Así como vas, en seis meses no alcanza: tendrías que apartar {pesos(cada)} de cada pago y te sobran como {pesos(_abajo(sobra))}."
            if sobra < cada else f" Así como vas, en seis meses no alcanza sin tocar algo; apartando {pesos(cada)} de cada pago lo juntas en ese tiempo.")


def me_alcanza(f: Foto, monto: int, que: str = "", meses: int = 0) -> str:
    if aviso := falta(f):
        return aviso
    color, por = alcanza(f, monto)
    out = f"Semáforo {color}{f' para {que}' if que else ''}. {por}."
    if meses > 1:
        out = f"A meses o a crédito no te lo recomiendo: serían {pesos(-(-monto // meses))} al mes por {meses} meses, otra deuda. De contado: {out}"
    return out + ("" if color == "verde" else _espera(f, monto)) + (_sin_fecha(f) if color != "rojo" else "")


def cuando(f: Foto, monto: int, que: str = "") -> str:
    if aviso := falta(f, sueldo=True):
        return aviso
    color, por = alcanza(f, monto)
    if color == "verde":
        return f"Hoy mismo{f' puedes comprar {que}' if que else ''}. {por}."
    return f"Hoy no conviene. {por}.{_espera(f, monto)}" if color == "amarillo" else f"Hoy no. {por}.{_espera(f, monto)}"


def _llega(f: Foto, falta_: int, cada: int) -> date | None:
    """El pago con el que se junta [falta_] apartando [cada] por pago (hasta 10 años)."""
    n = -(-falta_ // cada) if cada > 0 else 0
    if not 0 < n <= 12 * len(f.dias) * 10:
        return None
    pagos = [i.dia for i in f.ingresos(f.hoy + timedelta(days=31 * (n // len(f.dias) + 2))) if i.pago]
    return pagos[n - 1] if len(pagos) >= n else None


def metas(f: Foto, que: str = "", monto: int | None = None, para: date | None = None) -> str:
    """Cuánto apartar por pago para cada meta, o para una nueva (nombre, monto y fecha)."""
    if aviso := falta(f, sueldo=True):
        return aviso
    conocida = next((m for m in f.metas if que and _mismo(que, m["nombre"])), None)
    libre = max(0, (f.margen or 0) - sum(m["pide"] for m in f.metas if m.get("cabe") and m is not conocida))
    lista = [m for m in f.metas if m is conocida] if conocida else [] if monto else f.metas
    if conocida and (monto or para):
        total = monto or conocida["total"]
        conocida = {**conocida, "total": total, "falta": max(0, total - conocida["lleva"]), "para": para or conocida["para"], "pide": None}
        lista = [conocida]
    if monto and not lista:
        lista = [{"nombre": que or "esa meta", "falta": monto, "total": monto, "lleva": 0, "para": para, "pide": None, "nueva": True}]
    if not lista:
        return "No hay metas en Ábaco. Pregúntale qué quiere juntar, cuánto y para cuándo; se guarda con " + GUARDA.format(h="crear_meta", d="{nombre, monto, fecha}") + "."
    out = []
    for m in lista:
        if not m["falta"]:
            out.append(f"{m['nombre']}: ya está junta, {pesos(m['lleva'])}.")
            continue
        base = f"{m['nombre']}: faltan {pesos(m['falta'])}" + (f" de {pesos(m['total'])}" if m["lleva"] else "")
        if m["para"] and m["para"] <= f.hoy:
            out.append(f"{base} y la fecha ya pasó: pregúntale otra.")
        elif m["para"]:
            n = sum(1 for i in f.ingresos(m["para"] - UN_DIA) if i.pago)   # una nueva empieza con el siguiente pago
            pide = m["pide"] or (_arriba(m["falta"], n) if n else m["falta"])
            entra = m["cabe"] if m["pide"] else n > 0 and pide <= libre
            if entra:
                out.append(f"{base}. Aparta {pesos(pide)} de cada pago para llegar {decir_dia(m['para'], f.hoy)}.")
            else:
                d = _llega(f, m["falta"], libre)
                out.append(f"{base}. Para {decir_dia(m['para'], f.hoy)} no cabe: pide {pesos(pide)} por pago y te sobran como {pesos(_abajo(libre))}."
                           + (f" Una fecha realista es {decir_dia(d, f.hoy)}." if d else " Primero hay que bajar gastos o cobros."))
        else:
            cada = f.ahorro_fijo or libre
            d = _llega(f, m["falta"], cada)
            out.append(f"{base}, sin fecha. " + (f"Apartando {pesos(cada)} de cada pago llegas {decir_dia(d, f.hoy)}." if d else "Con lo que te sobra ahora no se junta."))
    if any(m.get("nueva") for m in lista):
        out.append("Si la quiere, guárdala con " + GUARDA.format(h="crear_meta", d="{nombre, monto, fecha}") + ".")
    elif conocida and (monto or para):
        out.append("Si le parece, cámbiala con " + GUARDA.format(h="cambiar_meta", d="{meta, monto, fecha}") + ".")
    return " ".join(out)


def resumen(f: Foto) -> str:
    if aviso := falta(f):
        return aviso
    h = para_hoy(f)
    pagos = f"Cobras los días {_y(['último' if d == 31 else str(d) for d in f.dias])}" + (f", {pesos(f.sueldo)} cada vez" if f.sueldo else "") \
        + (f", y {pesos(f.extra[1])} extra el {f.extra[0]}" if f.extra else "")
    cobros = [c for c in f.cobros(h.hasta) if c.dia < h.hasta] if h.hasta > f.hoy else []
    vienen = " Antes te cobran: " + "; ".join(f"{c.nombre} {pesos(c.monto)} {decir_dia(c.dia, f.hoy)}" for c in cobros[:6]) + (f" y {len(cobros) - 6} más" if len(cobros) > 6 else "") + "." if cobros else ""
    ahorro = (f" De esta quincena ya apartaste {pesos(f.apartado)}." if f.apartado else "") + (f" Falta apartar {pesos(f.reserva)}." if f.reserva else "")
    margen = f" De cada pago te sobran como {pesos(_abajo(f.margen))}." if f.margen is not None and f.margen > 0 else " Lo que te cobran y gastas ya se lleva todo lo que entra." if f.margen is not None else ""
    return f"{h.linea}. {_razon(f, h.hasta)}{vienen} {pagos}.{ahorro}{margen}{_sin_fecha(f)}"


# ---------------------------------------------------------------- avisos

@dataclass(frozen=True)
class Aviso:
    clave: str           # «tema:qué»: no se repite, y de cada tema va uno al día
    texto: str
    nota: str            # con qué se queda la conversación, para que se entienda la respuesta
    urgente: bool = False


def puede_hablar(ahora: datetime, urgente: bool = False) -> bool:
    """De 7 a 22; de lunes a viernes de 7 a 17 Jean trabaja y solo pasa lo urgente."""
    if not 7 <= ahora.hour < 22:
        return False
    return urgente or ahora.weekday() >= 5 or ahora.hour >= 17


def avisos(snap, ahora: datetime, ya_dichos: dict[str, str]) -> list[Aviso]:
    """Lo que vale la pena decir ahora, lo más urgente primero. [ya_dichos]: clave → fecha en que se dijo (AAAA-MM-DD). Con una copia vieja,
    sin datos o de un Ábaco anterior, nada."""
    f, _ = lee(snap, ahora)
    if f is None:
        return []
    dia = f.hoy.isoformat()
    temas = {k.split(":", 1)[0] for k, v in ya_dichos.items() if v == dia}
    todos = [a for a in (_aviso_cobro(f, ya_dichos), _aviso_ahorro(f), _aviso_uso(f, ya_dichos)) if a]
    return [a for a in todos if a.clave not in ya_dichos and a.clave.split(":", 1)[0] not in temas]


def _aviso_cobro(f: Foto, ya: dict) -> Aviso | None:
    fin = f.hoy + timedelta(days=2)
    cobros, entra, tiene = f.cobros(fin), f.ingresos(fin), f.disponible
    for d in (f.hoy, f.hoy + UN_DIA, fin):
        llega = [i for i in entra if i.dia == d]
        if any(i.monto is None for i in llega):
            return None   # ese día cobra y no se sabe cuánto: no se puede decir que no alcanza
        tiene += sum(i.monto for i in llega)
        de_hoy = [c for c in cobros if c.dia == d]
        antes, tiene = tiene, tiene - sum(c.monto for c in de_hoy)
        clave = f"cobro:{d.isoformat()}:{'+'.join(sorted(c.nombre.casefold() for c in de_hoy))}"
        if not de_hoy or tiene >= f.colchon or clave in ya:
            continue
        cuando_ = decir_dia(d, f.hoy) if (d - f.hoy).days < 2 else "pasado mañana"
        cobran = f"Señor, {cuando_} le cobran {pesos(sum(c.monto for c in de_hoy))} de {_nombres(de_hoy)}"
        resto = f" y tendría {pesos(antes)}: le faltan {pesos(-tiene)}." if tiene < 0 else f" y le quedarían {pesos(tiene)}, menos que su colchón de {pesos(f.colchon)}."
        return Aviso(clave, cobran + resto, "(Aviso del programa sobre un cobro que viene, con datos de Ábaco)", d <= f.hoy + UN_DIA)
    return None


def _aviso_ahorro(f: Foto) -> Aviso | None:
    """Día de pago (o sueldo recién anotado) y nada apartado todavía: pregunta cuánto."""
    if not f.dias:
        return None
    if f.pago_hoy:
        dia, abre = f.hoy, "hoy es día de pago"
    elif (f.hoy - f.ultimo_pago).days <= 2 and f._sueldo_entre(f.ultimo_pago - timedelta(days=3), f.hoy) and not f.apartado:
        dia, abre = f.adelantado or f.ultimo_pago, "ya cayó su pago"
    else:
        return None
    propone = f" Propongo {pesos(f.ahorro)}." if f.ahorro else ""
    return Aviso(f"ahorro:{dia.isoformat()}", f"Señor, {abre}. ¿Cuánto quiere apartar para ahorro?{propone}",
                 "(Aviso del programa: es día de pago. Si contesta una cantidad, o acepta la propuesta, anótala con " + GUARDA.format(h="apartar_ahorro", d="{ahorro, monto}")
                 + (f"; sus ahorros: {', '.join(m['nombre'] for m in f.metas[:5])}" if f.metas else "; si no tiene ninguno, crear_ahorro {nombre, monto}")
                 + ". Si dice que nada, no insistas.)")


AL_MES = {"weekly": Fraction(52, 12), "biweekly": Fraction(26, 12), "yearly": Fraction(1, 12)}


def _uso(nombre: str) -> str:
    return " ".join(sorted(palabras(nombre))) or nombre.strip().casefold()


def _aviso_uso(f: Foto, ya: dict) -> Aviso | None:
    """Ábaco no sabe si algo se usa: se pregunta, una suscripción al mes, la más cara de la que no se haya preguntado."""
    hace = lambda dias: (f.hoy - timedelta(days=dias)).isoformat()
    if any(k.startswith("uso:") and v > hace(30) for k, v in ya.items()):
        return None
    veces = lambda paso: AL_MES.get(paso, Fraction(len(f.dias) or 2) if paso == "payday" else Fraction(1))
    subs = [(int(monto * veces(paso)), nombre, "" if paso == "monthly" else "como ") for de, nombre, monto, _, (paso, _), _ in f._series
            if de == "suscripcion" and not palabras(nombre) & {p for n in NECESARIOS for p in palabras(n)} and f"usa:{_uso(nombre)}" not in ya
            and not any(k.startswith(f"uso:{_uso(nombre)}:") for k in ya)]
    if not subs:
        return None
    costo, nombre, como = max(subs)
    return Aviso(f"uso:{_uso(nombre)}:{f.hoy:%Y-%m}", f"Señor, {nombre} le cuesta {como}{pesos(_abajo(costo))} al mes. ¿La sigue usando?",
                 f"(Aviso del programa. Cuando conteste, guarda su respuesta con uso_de_suscripcion, nombre «{nombre}»)")


# ---------------------------------------------------------------- la copia, los avisos y las herramientas

CACHE = 600.0                    # la copia sirve 10 minutos, si nada cambió en Ábaco
RONDAS = (7, 12, 17, 20)         # a partir de qué horas se revisa si hay algo que avisar: cuatro copias al día como mucho
FALLOS = 3                       # con el teléfono apagado se prueba tres veces por ronda, cada media hora
REINTENTO = 1800.0
SIN_REMEDIO = {"no_instalada": "Ábaco no está instalada en el teléfono.", "firma": "Ábaco no reconoce esta Aurora: apaga y enciende Ajustes → Compartir con Aurora.",
               "apagada": "En Ábaco falta encender Ajustes → Compartir con Aurora.", "vacia": "Ábaco aún no tiene una copia lista: abre Ábaco una vez."}


class Dinero:
    """Pide la copia de Ábaco, la guarda un rato y la olvida en cuanto algo cambia allá (lo oye de la cola de órdenes)."""

    def __init__(self, outbox, store=None, now: Callable[[], datetime] = datetime.now, clock=time.monotonic, wait: float = 8.0,
                 maneja: Callable[[], bool] = lambda: False):
        self._maneja = maneja           # en el coche no se le habla de cobros: se le dice al bajar
        self._outbox, self._store, self._now, self._clock, self._wait = outbox, store, now, clock, wait
        self._lock = threading.Lock()   # solo para leer o cambiar la copia: nunca se queda tomado mientras se espera al teléfono
        self._snap: dict | None = None
        self._cuando = 0.0
        self._version = 0               # sube con cada cambio: una copia pedida antes del cambio ya no se guarda
        self._pedidas: dict[str, int] = {}
        self._pronto = False            # se anotó un ingreso: revisar sin esperar la siguiente ronda
        self._espera, self._fallos = float("-inf"), 0
        self.avisa: Callable[[str, str], bool] | None = None   # lo pone main: decirlo en el teléfono y dejarlo en la conversación
        outbox.oyentes.append(self._oye)

    # ---- la copia

    def _oye(self, cid: str, cmd: dict, res: tuple[bool, str] | None) -> None:
        """Cada orden que sale (res=None) y cada acuse. Lo que anota en Ábaco invalida al salir y al volver."""
        tipo = cmd.get("type")
        if tipo in ("abaco_add", "abaco_undo") or (tipo == "app_run" and cmd.get("app") == "abaco"):
            with self._lock:
                self._snap, self._version = None, self._version + 1
                if res and res[0] and ((cmd.get("request") or {}).get("kind") == "ingreso" or cmd.get("tool") in ("registrar_ingreso", "registrar_varios")):
                    self._pronto = True
        elif tipo == "abaco":
            with self._lock:
                if res is None:
                    if len(self._pedidas) > 50:
                        self._pedidas.clear()
                    self._pedidas[cid] = self._version
                    return
                vigente = self._pedidas.pop(cid, None) == self._version
            if vigente and res[0]:
                try:
                    snap = json.loads(res[1])
                except ValueError:
                    return
                with self._lock:
                    if isinstance(snap, dict):
                        self._snap, self._cuando = snap, self._clock()

    def copia(self, espera: float | None = None) -> tuple[dict | None, str]:
        """La copia, guardada o recién pedida; o (None, motivo)."""
        with self._lock:
            if self._snap is not None and self._clock() - self._cuando < CACHE:
                return self._snap, ""
        res = self._outbox.wait(self._outbox.push({"type": "abaco"}), self._wait if espera is None else espera)
        if res is None:
            return None, "Se lo pedí al teléfono, pero no confirmó. No des ningún número."
        ok, detalle = res
        if not ok:
            return None, SIN_REMEDIO.get(detalle, f"No pude leer Ábaco: {detalle}")
        try:
            snap = json.loads(detalle)
        except ValueError:
            snap = None
        return (snap, "") if isinstance(snap, dict) else (None, "No pude leer la copia de Ábaco (formato inesperado).")

    # ---- lo que se enseña y lo que se contesta

    def finanzas(self) -> dict:
        """GET /finanzas: {today, until, line}, o {} si no hay un número cierto que enseñar."""
        snap, _ = self.copia(20.0)   # el teléfono es quien pregunta, así que está despierto
        f, _ = lee(snap, self._now())
        if f is None or falta(f):
            return {}
        h = para_hoy(f)
        return {"today": max(0, h.puede) / 100, "until": h.hasta.isoformat(), "line": h.linea}

    def consulta(self, consulta: str = "hoy", que: str = "", monto=None, fecha: str = "", meses=0) -> str:
        consulta, que = (consulta or "hoy").strip().lower(), (que or "").strip()[:80]
        if consulta not in CONSULTAS:
            return f"Puedo contestar: {', '.join(CONSULTAS)}."
        precio = centavos(monto)
        if monto not in (None, "") and (precio is None or not 0 < precio <= TOPE):
            return "Ese monto no se entiende: pregúntale cuánto es."
        if consulta in ("me_alcanza", "cuando") and precio is None:
            return "Falta el precio: pregúntale cuánto cuesta."
        para = None
        if fecha:
            try:
                para = date.fromisoformat(str(fecha)[:10])
            except ValueError:
                return "La fecha va como AAAA-MM-DD."
        snap, motivo = self.copia()
        if snap is None:
            return motivo
        f, motivo = lee(snap, self._now())
        if f is None:
            return motivo
        try:
            plazo = min(max(int(meses or 0), 0), 120)
        except (TypeError, ValueError):
            plazo = 0
        if consulta == "me_alcanza" or (consulta == "cuando" and plazo > 1):
            return me_alcanza(f, precio, que, plazo)
        return {"hoy": lambda: hoy(f), "cuando": lambda: cuando(f, precio, que), "metas": lambda: metas(f, que, precio, para), "resumen": lambda: resumen(f)}[consulta]()

    # ---- avisos

    def _dichos(self) -> dict[str, str]:
        try:
            d = json.loads(self._store.setting("dinero_avisos") or "{}")
            return {str(k): str(v) for k, v in d.items()} if isinstance(d, dict) else {}
        except ValueError:
            return {}

    def _apunta(self, clave: str) -> None:
        hoy_ = self._now().date()
        viejo = (hoy_ - timedelta(days=400)).isoformat()
        self._store.set_setting("dinero_avisos", json.dumps({k: v for k, v in {**self._dichos(), clave: hoy_.isoformat()}.items() if v >= viejo}, ensure_ascii=False))

    def usa(self, nombre: str, la_usa: bool) -> str:
        """Recuerda si sigue usando una suscripción, para no volver a preguntarlo."""
        if not (nombre or "").strip():
            return "¿De qué suscripción? Falta el nombre."
        self._apunta(f"usa:{_uso(nombre)}")
        if la_usa:
            return f"Anotado: sí usa {nombre}. No lo vuelvo a preguntar."
        return (f"Anotado: ya no usa {nombre}. Dile que la cancele con quien la cobra, y ofrécele quitarla de sus cuentas con "
                + GUARDA.format(h="pausar_suscripcion", d="{suscripcion}") + ".")

    def tick(self) -> bool:
        """Una vuelta del reloj del hub. Pide la copia a lo mucho en cuatro rondas al día y dice una cosa por ronda. True si avisó."""
        ahora = self._now()
        if self._store is None or self.avisa is None or not puede_hablar(ahora, urgente=True) or self._clock() < self._espera or self._maneja():
            return False
        ronda = f"{ahora.date().isoformat()}:{max(h for h in RONDAS if h <= ahora.hour)}"
        if self._store.setting("dinero_ronda") == ronda and not (self._pronto and puede_hablar(ahora)):
            return False
        snap, motivo = self.copia()
        if snap is None:
            self._fallos += 1
            self._espera = self._clock() + REINTENTO
            if self._fallos >= FALLOS or motivo in SIN_REMEDIO.values():
                self._cierra(ronda)
            return False
        lista = [a for a in avisos(snap, ahora, self._dichos()) if puede_hablar(ahora, a.urgente)]
        if lista and not self.avisa(lista[0].texto, lista[0].nota):   # hay otra pregunta esperando su «sí»: en un rato
            self._espera = self._clock() + 120
            return False
        if lista:
            self._apunta(lista[0].clave)
        self._cierra(ronda)
        return bool(lista)

    def _cierra(self, ronda: str) -> None:
        self._store.set_setting("dinero_ronda", ronda)
        self._fallos, self._pronto = 0, False


CONSULTAS = ("hoy", "me_alcanza", "cuando", "metas", "resumen")


def dinero_tools(d: Dinero) -> list[Tool]:
    return [
        Tool("dinero", "Hace las cuentas con los datos de Ábaco. hoy: cuánto puede gastar; me_alcanza: si compra algo (monto); cuando: qué día le alcanza (monto); "
             "metas: cuánto apartar por pago (o una nueva: que, monto, fecha); resumen: todo. Solo calcula, no guarda.",
             {"type": "object", "properties": {
                 "consulta": {"type": "string", "enum": list(CONSULTAS)},
                 "que": {"type": "string", "description": "qué quiere comprar o nombre de la meta"},
                 "monto": {"type": "number", "description": "pesos"},
                 "fecha": {"type": "string", "description": "AAAA-MM-DD, para la meta"},
                 "meses": {"type": "integer", "description": "solo si sería a meses o a crédito"}},
              "required": ["consulta"]}, d.consulta),
        Tool("uso_de_suscripcion", "Guarda si el usuario sigue usando una suscripción, cuando lo contesta.",
             {"type": "object", "properties": {"nombre": {"type": "string"}, "la_usa": {"type": "boolean"}}, "required": ["nombre", "la_usa"]}, d.usa),
    ]
