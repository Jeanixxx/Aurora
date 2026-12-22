"""Suponer en lugar de preguntar (0.30).

Jean pidió que Aurora haga pocas preguntas. Hasta la 0.29 el código frenaba y hacía preguntar al modelo en cuatro casos
que casi siempre tienen una respuesta obvia: una hora de madrugada que nadie dijo («a las 4»), una hora que ya pasó hoy y
«mañana» dicho de madrugada (0.30.1: algo parecido a lo ya apuntado se vuelve a preguntar, como pidió Jean). Aquí el código decide lo razonable, lo guarda y
deja una frase corta para que Aurora diga qué entendió; si se equivocó, Jean lo corrige con una frase («no, de madrugada»).

Lo que sigue preguntando, porque un error ahí cuesta: a quién se envía algo, dinero (Ábaco), borrar, un contacto que no
se sabe cuál es y algo parecido a lo ya apuntado (tools.py, _twin_ask). Sin Android ni base de datos: se prueba sola.
"""
from __future__ import annotations

import re
from dataclasses import dataclass
from datetime import datetime, timedelta

from .similar import palabras
from .when import fecha, manana_dudoso, ya_paso


@dataclass(frozen=True)
class Hora:
    """La hora que se va a guardar y, si cambió respecto a la que mandó el modelo, la frase que lo explica."""
    when: datetime
    aviso: str = ""


def decidir_hora(when: datetime, heard: str, now: datetime, *, confirmado_madrugada: bool = False,
                 se_repite: bool = False) -> Hora:
    """La hora que tiene sentido para lo que dijo la persona.

    - De 0:00 a 5:59 sin que dijera «madrugada», «de la mañana», «temprano» o «am»: la misma hora de la tarde.
    - De una sola vez y ya pasó hoy: la misma hora de la tarde si todavía no llega (dijo «a las 8» a las 2 de la tarde);
      si no, mañana a esa hora.
    - «Mañana» dicho de madrugada (0:00 a 4:59): hoy, después de dormir.
    """
    avisos = []
    # «mañana» de madrugada: casi siempre es hoy, después de dormir
    if manana_dudoso(when.date(), heard, now):
        when -= timedelta(days=1)
        avisos.append(f"entendí hoy {fecha(when.date())}, después de dormir")
    # «a las 4» casi nunca es de madrugada
    if when.hour < 6 and not confirmado_madrugada and not dijo_temprano(heard):
        when += timedelta(hours=12)
        avisos.append("entendí a las 12 del día" if when.hour == 12 else f"entendí a las {when.hour - 12} de la tarde")
    # de una sola vez y ya pasó: la de la tarde si todavía no llega; si no, mañana
    if not se_repite and ya_paso(when, now):
        tarde = when + timedelta(hours=12)
        if when.hour < 12 and tarde.date() == when.date() and not ya_paso(tarde, now) and not dijo_temprano(heard):
            when = tarde
            avisos.append(f"entendí a las {when.hour - 12} de la {'noche' if when.hour >= 19 else 'tarde'}, porque las {when.hour - 12} de la mañana ya pasaron")
        else:
            while ya_paso(when, now):
                when += timedelta(days=1)
            avisos.append(f"esa hora ya había pasado hoy, así que lo dejé para mañana {fecha(when.date())}" if when.date() == now.date() + timedelta(days=1)
                          else f"esa hora ya había pasado, así que lo dejé para el {fecha(when.date())}")
    return Hora(when, "; ".join(avisos))


def dijo_temprano(heard: str) -> bool:
    """La persona dijo que sí era temprano: «madrugada», «de la mañana», «temprano», «am», «0:30»."""
    return bool(_DIJO_TEMPRANO.search(heard or ""))


_DIJO_TEMPRANO = re.compile(r"madrugada|de la mañana|en la mañana|por la mañana|temprano|\ba\.?\s?m\b|\b(0|00):\d\d", re.IGNORECASE)


def mismo_texto(a: str, b: str) -> bool:
    """Las dos frases dicen exactamente lo mismo (sin acentos, mayúsculas, signos ni palabras de relleno)."""
    a_, b_ = palabras(a), palabras(b)
    return bool(a_) and a_ == b_
