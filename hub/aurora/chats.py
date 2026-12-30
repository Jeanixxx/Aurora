"""0.34: a qué chat va un mensaje, antes de preguntar «¿La envío?».

El teléfono dice qué chats puede contestar ahora mismo (orden «chats») y aquí se busca el que se llama EXACTAMENTE así, sin contar acentos
ni mayúsculas: «Ana» nunca acaba en «Fiesta de Ana». Si hay varios, o solo parecidos, no se propone nada: se pregunta cuál, con su app y si
es un grupo. Lo que se manda tras el sí es ese nombre y esa app, aunque mientras lleguen otros avisos (el teléfono vuelve a comprobarlo).
"""
import json
import re
import unicodedata
from dataclasses import dataclass

from .outbox import Outbox

DICE = 5   # cuántos chats se nombran, a lo mucho
_CUENTA = re.compile(r"\s*\(\d+ (?:mensajes?|messages?|nuevos?|new)(?: [a-z]+)?\)$")   # WhatsApp agrega «(3 mensajes)» al nombre del grupo


@dataclass(frozen=True)
class Chat:
    nombre: str
    app: str        # el paquete: es lo que entiende el teléfono
    app_name: str
    grupo: bool

    def dice(self) -> str:
        return f"{self.nombre} ({'grupo, ' if self.grupo else ''}{self.app_name})"

    def destino(self) -> str:
        """Para la pregunta: «el grupo Fiesta de Ana, en WhatsApp»."""
        return f"{'el grupo ' if self.grupo else ''}{self.nombre}, en {self.app_name}"


def plano(s: str) -> str:
    """Igual que Chats.plano del teléfono: sin mayúsculas, acentos, espacios de más ni la cuenta de mensajes."""
    s = "".join(c for c in unicodedata.normalize("NFD", str(s or "")) if unicodedata.category(c) not in ("Mn", "Cf")).lower()
    return _CUENTA.sub("", " ".join(s.split())).strip()


def _parecido(quiere: str, nombre: str) -> bool:
    a, b = set(re.findall(r"\w+", quiere)), set(re.findall(r"\w+", nombre))
    return bool(a and b) and (quiere in nombre or nombre in quiere or any(x == y or (min(len(x), len(y)) >= 4 and (x.startswith(y) or y.startswith(x)))
                                                                         for x in a for y in b if min(len(x), len(y)) > 2))


def _lista(chats: list[Chat]) -> str:
    return "; ".join(c.dice() for c in chats[:DICE]) + (f"; y {len(chats) - DICE} más" if len(chats) > DICE else "")


class Chats:
    def __init__(self, outbox: Outbox, wait: float = 8.0):
        self._outbox, self._wait = outbox, wait

    def ahora(self) -> tuple[list[Chat] | None, str]:
        """(los chats que se pueden contestar, ""); (None, "") si la app del teléfono es de antes y no sabe decirlo; (None, por qué) si no contestó."""
        res = self._outbox.wait(self._outbox.push({"type": "chats"}), self._wait)
        if res is None:
            return None, "el teléfono no contestó qué chats puedo responder ahora"
        try:
            items = json.loads(res[1]) if res[0] else None
        except ValueError:
            items = None
        if not isinstance(items, list):
            return None, ""
        return [Chat(str(c["chat"]), str(c.get("app") or ""), str(c.get("app_name") or c.get("app") or "su teléfono"), c.get("group") is True)
                for c in items if isinstance(c, dict) and str(c.get("chat") or "").strip()], ""

    def elige(self, nombre: str, app: str = "") -> tuple[Chat | None, str]:
        """(el chat, "") o (None, qué decirle al usuario). (None, "") = teléfono de antes: se propone solo con el nombre."""
        todos, why = self.ahora()
        if todos is None:
            return None, f"NO preparado: {why}. Dile que lo intente otra vez." if why else ""
        quiere, de = plano(nombre), re.sub(r"[^a-z0-9]", "", plano(app))
        hay = [c for c in todos if not de or de in re.sub(r"[^a-z0-9]", "", plano(c.app_name) + c.app.lower())]
        exactos = [c for c in hay if plano(c.nombre) == quiere] if quiere else []
        if len(exactos) == 1:
            return exactos[0], ""
        if exactos:
            if len({c.app for c in exactos}) == 1:   # ni con la app se distinguen: el teléfono tampoco sabría a cuál
                return None, (f"NO preparado: hay {len(exactos)} chats que se llaman igual en {exactos[0].app_name}: {_lista(exactos)}. Desde aquí no "
                              "puedo elegir entre ellos: díselo, y que ese lo conteste él desde la notificación.")
            return None, (f"NO preparado: hay varios chats que se llaman «{nombre}»: {_lista(exactos)}. Pregúntale cuál, diciendo la app y si es grupo, "
                          "y vuelve a llamar con «app». No propongas enviar nada aún.")
        parecidos = [c for c in hay if _parecido(quiere, plano(c.nombre))]
        if parecidos:
            return None, (f"NO preparado: no hay un chat que se llame exactamente «{nombre}». Parecidos: {_lista(parecidos)}. Pregúntale cuál es, diciendo "
                          "la app y si es grupo, y vuelve a llamar con ese nombre completo. No propongas enviar nada aún.")
        otros = f" Ahora mismo puede ser a: {_lista(todos)}." if todos else ""
        return None, (f"NO preparado: no hay un aviso reciente de «{nombre}»{f' en {app}' if app else ''}, y solo se puede contestar a chats que acaban "
                      f"de escribir.{otros} Díselo claro.")
