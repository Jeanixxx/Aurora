"""0.35: reescribe requirements.lock con la huella de cada librería, para que pip rechace un paquete alterado.
Uso (desde hub/, tras cambiar una versión en requirements.lock):  python fijar_librerias.py
Las huellas son las que publica PyPI, de todos los archivos de esa versión: el mismo lock sirve en la PC y en GitHub."""
import json
import re
import urllib.request
from pathlib import Path

LOCK = Path(__file__).with_name("requirements.lock")
CONTINUA = " \\\n    "   # así parte pip una línea larga


def huellas(nombre: str, version: str) -> list[str]:
    with urllib.request.urlopen(f"https://pypi.org/pypi/{nombre}/{version}/json", timeout=30) as r:
        return sorted({f["digests"]["sha256"] for f in json.load(r)["urls"]})


def main() -> None:
    salida = []
    for linea in LOCK.read_text(encoding="utf-8").splitlines():
        if linea.startswith("#"):
            salida.append(linea)
        elif m := re.match(r"([\w.-]+)==([\w.]+)( ; sys_platform == '\w+')?", linea):
            salida.append(CONTINUA.join([m.group(0).strip(), *(f"--hash=sha256:{h}" for h in huellas(m[1], m[2]))]))
    LOCK.write_text("\n".join(salida) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
