"""0.32 (fase 4 del plan): Aurora sin Claude. Si Claude no contesta (sin internet, sin saldo, caído), lo sencillo se
resuelve con código: «agrega leche y pan a compras», «¿qué tengo que comprar?», «mis pendientes», «anota una nota: …».
Lo que no cabe en una regla va al modelo local de la PC si Jean lo encendió (modelo_local.py, llama.cpp); si no, Aurora
dice que Claude no responde, como siempre.

Las reglas usan las mismas herramientas que Claude, así que las mismas protecciones siguen: lo parecido a lo ya anotado
se pregunta (con la misma puerta, ReplyGate), y nada envía, llama, borra ni toca dinero.
"""
import re
from dataclasses import dataclass

from .reply_gate import ReplyGate
from .tools import Tool


@dataclass(frozen=True)
class Plan:
    herramienta: str
    datos: dict


_VERBO = r"(?:agr[eé]ga|a[ñn]ade|pon|apunta|anota|mete)(?:me|le)?"
_FIN = r"[\s.!¡?¿]*$"
_COMPRAS_ALTA = re.compile(rf"^{_VERBO}\s+(?P<cosas>.+?)\s+(?:a|en)\s+(?:la\s+|mi\s+)?(?:lista\s+de\s+)?(?:las\s+)?compras{_FIN}")
_COMPRAS_LEER = re.compile(r"^(?:qu[eé]\s+(?:tengo|hay)\s+que\s+comprar|qu[eé]\s+me\s+falta\s+comprar|(?:mi|la)\s+lista\s+de\s+"
                           rf"(?:las\s+)?compras|qu[eé]\s+hay\s+en\s+(?:la\s+lista\s+de\s+|mis\s+)?compras){_FIN}")
_PENDIENTES = re.compile(rf"^(?:qu[eé]\s+pendientes\s+tengo|mis\s+pendientes|(?:dime|l[eé]e(?:me)?)\s+(?:mis\s+)?pendientes){_FIN}")
_RECORDATORIOS = re.compile(rf"^(?:qu[eé]\s+recordatorios\s+tengo|mis\s+recordatorios){_FIN}")
_NOTA = re.compile(r"^(?:anota|apunta|guarda)(?:me)?\s+(?:una\s+)?nota\s*[:,]?\s+(?P<t>.+?)[\s.]*$")
_PENDIENTE = re.compile(r"^(?:agr[eé]ga|anota|apunta|pon)(?:me)?\s+(?:un\s+)?pendiente\s*[:,]?\s+(?P<t>.+?)[\s.]*$")


def entender(texto: str) -> list[Plan] | None:
    """Lo que pide [texto] en herramientas del hub, si es algo sencillo; None si no lo entiende una regla."""
    t = " ".join((texto or "").strip().lstrip("¿¡").split())
    bajo = t.lower()
    if not bajo:
        return None
    if m := _COMPRAS_ALTA.match(bajo):
        cosas = [c.strip(" .") for c in re.split(r",\s*|\s+y\s+", t[m.start("cosas"):m.end("cosas")]) if c.strip(" .")]
        return [Plan("add_task", {"text": c, "lista": "compras"}) for c in cosas[:15]] or None
    if _COMPRAS_LEER.match(bajo):
        return [Plan("list_tasks", {"lista": "compras"})]
    if _PENDIENTES.match(bajo):
        return [Plan("list_tasks", {})]
    if _RECORDATORIOS.match(bajo):
        return [Plan("list_reminders", {})]
    if m := _NOTA.match(bajo):
        return [Plan("add_note", {"text": t[m.start("t"):m.end("t")], "es_nota": True})]
    if m := _PENDIENTE.match(bajo):
        return [Plan("add_task", {"text": t[m.start("t"):m.end("t")]})]
    return None


_PREGUNTA = re.compile(r"Pregúntale(?: al usuario)?(?: exactamente)?:\s*(.+)", re.S)
_AL_MODELO = re.compile(r"\s*(?:Dile[^.]*\.|Si de verdad[^.]*\.|No preguntes\.|Usa [a-z_]+[^.]*\.)")


def a_voz(salida: str) -> str:
    """Lo que devolvió una herramienta (escrito para Claude) dicho para Jean: sin números internos ni notas al modelo."""
    s = (salida or "").strip()
    if m := _PREGUNTA.search(s):
        return m.group(1).strip()
    s = re.sub(r"\s*\(#\d+\)", "", s)
    s = re.sub(r"#\d+\s+", "", s)
    s = _AL_MODELO.sub("", s).strip()
    return s[:700] or "Listo."


class Respaldo:
    """Primero las reglas; si no, el modelo local; si tampoco, None (y Aurora dice que Claude no responde)."""

    def __init__(self, tools: list[Tool], gate: ReplyGate, local=None):
        self._tools, self._gate, self._local = {t.name: t for t in tools}, gate, local

    def atender(self, texto: str) -> str | None:
        planes = entender(texto)
        if planes is not None and all(p.herramienta in self._tools for p in planes):
            return " ".join(self._hacer(p) for p in planes)
        if self._local is not None:
            from .modelo_local import AVISO, LOCALES
            dicho = self._local.responder(texto, [t for n, t in self._tools.items() if n in LOCALES])
            return AVISO + dicho if dicho else None
        return None

    def _hacer(self, p: Plan) -> str:
        out = str(self._tools[p.herramienta].fn(**p.datos))
        if out.startswith("NO guardado: ya existe") and self._gate.pending() is None:
            # lo parecido se pregunta (Jean, 21 y 22 de dic); el sí lo anota de todos modos, como «es otra»
            parecido = out.split("ya existe", 1)[1].split(". Pregúntale", 1)[0].strip()
            parecido = re.sub(r",\s*#\d+$", "", parecido)
            datos = {**p.datos, "es_otra": True}
            return self._gate.propose(f"Ya tienes {parecido}. ¿Lo anoto de todos modos?",
                                      lambda: a_voz(str(self._tools[p.herramienta].fn(**datos))),
                                      ok=lambda d: d or "Listo.", fail="No pude anotarlo", verb="note", local=True)
        if out.startswith("NO guardado"):
            return "Eso ya lo tenías; no lo apunté dos veces."
        return a_voz(out)
