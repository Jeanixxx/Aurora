"""Suponer en lugar de preguntar (0.29).

Jean pidió que Aurora haga pocas preguntas. Hasta la 0.28 el código frenaba y hacía preguntar al modelo en cuatro casos
que casi siempre tienen una respuesta obvia: una hora de madrugada que nadie dijo («a las 4»), una hora que ya pasó hoy,
«mañana» dicho de madrugada y algo parecido a lo que ya estaba apuntado. Aquí el código decide lo razonable, lo guarda y
deja una frase corta para que Aurora diga qué entendió; si se equivocó, Jean lo corrige con una frase («no, de madrugada»).

Lo que sigue preguntando, porque un error ahí cuesta: a quién se envía algo, dinero (Ábaco), borrar y un contacto que no
se sabe cuál es. Sin Android ni base de datos: se prueba sola.
"""
from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime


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
    raise NotImplementedError


def mismo_texto(a: str, b: str) -> bool:
    """Las dos frases dicen exactamente lo mismo (sin acentos, mayúsculas, signos ni palabras de relleno)."""
    raise NotImplementedError
