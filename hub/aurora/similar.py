"""¿Son la misma cosa? (0.27). Un pendiente y un recordatorio con casi el mismo texto suelen ser lo mismo apuntado dos veces:
al tachar uno, el otro se quedaba vivo. Aquí se compara texto sin acentos ni palabras de relleno; nunca se borra nada:
solo se avisa (al crear) o se enseña en pares para que la persona elija.
"""
import re

RELLENO = frozenset()   # palabras que no distinguen una cosa de otra («a», «de», «el», «recordar»…)


def palabras(text: str) -> frozenset[str]:
    """Las palabras que sí distinguen, sin acentos ni mayúsculas."""
    raise NotImplementedError


def parecidos(a: str, b: str) -> bool:
    """True si dos textos nombran la misma cosa («llevar factura a mi tía» y «llevarle la factura a la tía»)."""
    raise NotImplementedError


def suena_a_tarea(text: str) -> bool:
    """«Comprar espuma», «llevar el panal», «tengo que…»: algo por hacer, no un dato para guardar."""
    raise NotImplementedError


def pares(items: list[dict], descartados: set[str]) -> list[dict]:
    """Los pares de cosas abiertas que parecen la misma. Cada cosa: {"kind", "id", "text", "when"}.
    [descartados]: llaves de pares que la persona ya dijo que son distintos. Devuelve [{"a", "b", "key"}]."""
    raise NotImplementedError


def llave(a: dict, b: dict) -> str:
    """Llave estable de un par, sin importar el orden: «reminder:4|task:9»."""
    raise NotImplementedError
