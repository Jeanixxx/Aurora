"""Un teléfono con las cuatro apps de Jean, de mentira pero con sus catálogos de verdad (tests/catalogos). Cumplen el contrato v2: mismo id =
misma respuesta, solo aceptan los datos que declararon, y deshacer_aurora revierte una orden de Aurora y solo esa."""
import json
import threading
from pathlib import Path

CATALOGOS = Path(__file__).parent / "catalogos"
APPS_REALES = ("abaco", "filament", "eureka", "inicio")


def catalogo(app: str) -> dict:
    return json.loads((CATALOGOS / f"{app}.json").read_text(encoding="utf-8"))


def ejemplo(t: dict) -> dict:
    """Datos inventados para usar una herramienta: los obligatorios."""
    return {k: "80" if k in ("monto", "total", "valor", "cantidad", "extra", "tasa", "anos") else "6" if k == "meses" else f"cosa {k}"
            for k, v in t["params"].items() if not v.startswith("(opcional)")}


class App:
    def __init__(self, clave: str):
        self.tools = {t["name"]: t for t in catalogo(clave)["tools"]}
        self.hechas: list[dict] = []      # {id, tool, args, deshecha}
        self.recibos: dict[str, tuple[bool, str]] = {}
        self.falla = ""                   # si dice algo, la siguiente orden que escribe contesta eso y no hace nada

    def run(self, id: str, tool: str, args: dict) -> tuple[bool, str]:
        t = self.tools.get(tool)
        if t is None:
            return False, f"No sé hacer «{tool}»."
        if any(k not in t["params"] for k in args) or any(not isinstance(v, (str, int, float, bool)) for v in args.values()):
            return False, "datos que no pedí"
        if t["effect"] == "read":
            return True, f"Lo de {tool}: Ana debe 300."
        if id in self.recibos:
            return self.recibos[id]
        if self.falla:
            r, self.falla = (False, self.falla), ""
        elif tool == "deshacer_aurora":
            r = self._deshace(str(args.get("orden", "")))
        else:
            self.hechas.append({"id": id, "tool": tool, "args": args, "deshecha": False})
            r = (True, f"Hice {tool} {' '.join(map(str, args.values()))}".strip() + ".")
        self.recibos[id] = r
        return r

    def _deshace(self, orden: str) -> tuple[bool, str]:
        o = next((h for h in self.hechas if h["id"] == orden), None) if orden else (self.hechas[-1] if self.hechas else None)
        if o is None:
            return False, "No tengo guardada esa orden."
        if o["deshecha"]:
            return False, "Eso ya estaba deshecho."
        o["deshecha"] = True
        return True, f"Deshecho: {o['tool']}."

    def vivas(self) -> list[str]:
        return [h["tool"] for h in self.hechas if not h["deshecha"]]


class Telefono:
    """Recoge las órdenes del buzón como el de verdad (GET /commands) y contesta (POST /results)."""

    def __init__(self, outbox, **otras):
        self.apps = {a: App(a) for a in APPS_REALES}
        self.otras, self.sent, self._outbox = otras, [], outbox
        orig = outbox.push

        def push(cmd, on_delivered=None):
            cid = orig(cmd, on_delivered)
            self.sent.append({**cmd, "id": cid})
            threading.Timer(0.005, lambda: self._cumple({**cmd, "id": cid})).start()
            return cid
        outbox.push = push

    def _cumple(self, c: dict) -> None:
        self._outbox.pop_all()
        if c["type"] == "app_tools":
            r = (True, json.dumps({"tools": list(self.apps[c["app"]].tools.values())}, ensure_ascii=False)) if c["app"] in self.apps \
                else (False, f"Aurora no conoce la app «{c['app']}».")
        elif c["type"] == "app_run":
            r = self.apps[c["app"]].run(c["id"], c["tool"], c["args"])
        else:
            r = self.otras.get(c["type"], (False, f"esta versión de Aurora no sabe hacer «{c['type']}»; actualiza la app"))
            r = r(c) if callable(r) else r
        if r is not None:
            self._outbox.report(c["id"], *r)

    def corridas(self) -> list[dict]:
        return [c for c in self.sent if c["type"] == "app_run"]
