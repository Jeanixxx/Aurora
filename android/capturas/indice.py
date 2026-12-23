"""Arma el README.md y la lista.txt de la rama «capturas»: las ventanas dibujadas en Chrome y las del teléfono virtual.

Uso: python3 indice.py <carpeta de capturas> [rama] [commit]
Espera lista.txt (archivo, sección y título, separados por tabulador; la escribe pruebas-interfaz/capturas.py) y, si la prueba
corrió, la carpeta telefono/ (recorrido.py). Las fotos del teléfono se pasan a JPG para que la rama no pese.
"""
import os
import sys
from datetime import datetime, timezone

from PIL import Image

out, rama, commit = sys.argv[1], *(sys.argv[2:] + ["", ""])[:2]
gradle = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "build.gradle.kts"), encoding="utf-8").read()
version = gradle.split('versionName = "')[1].split('"')[0]
filas = [l.rstrip("\n").split("\t") for l in open(os.path.join(out, "lista.txt"), encoding="utf-8") if l.strip()]
tel = os.path.join(out, "telefono")
resultado = ""
if os.path.isdir(tel):
    for f in sorted(os.listdir(tel)):
        if f.endswith(".png"):
            im = Image.open(os.path.join(tel, f)).convert("RGB")
            im.resize((610, round(im.height * 610 / im.width)), Image.LANCZOS).save(os.path.join(tel, f[:-4] + ".jpg"), quality=86)
            os.remove(os.path.join(tel, f))
            filas.append([f"telefono/{f[:-4]}.jpg", "En el teléfono virtual", f[3:-4].replace("-", " ").capitalize()])
    r = os.path.join(tel, "resultado.txt")
    resultado = open(r, encoding="utf-8").read().strip() if os.path.exists(r) else "La prueba no terminó: ver telefono/registro.txt en el artefacto."
    if os.path.exists(os.path.join(tel, "hub.log")): os.remove(os.path.join(tel, "hub.log"))

lineas = ["# Capturas de Aurora", "", f"App {version} · rama `{rama}` · commit `{commit[:7]}` · {datetime.now(timezone.utc):%Y-%m-%d %H:%M UTC}.", "",
          "Datos inventados. Las primeras son la interfaz (`android/app/src/main/assets/interfaz`) en Chrome a 443 × 986, el tamaño del",
          "Motorola Edge 70 Fusion; las de «En el teléfono virtual» son la app instalada en Android 14 contra el hub de verdad.", "",
          "Cómo se hacen y cómo verlas: `docs/capturas.md` en la rama main.", ""]
for g in dict.fromkeys(f[1] for f in filas):
    lineas += [f"## {g}", ""]
    if g == "En el teléfono virtual" and resultado: lineas += ["```", resultado, "```", ""]
    lineas += [f'<a href="{a}"><img src="{a}" width="220" alt="{t}" title="{t}"></a>' for a, s, t in filas if s == g] + [""]
open(os.path.join(out, "README.md"), "w", encoding="utf-8").write("\n".join(lineas) + "\n")
open(os.path.join(out, "lista.txt"), "w", encoding="utf-8").writelines("\t".join(f) + "\n" for f in filas)
print(f"Índice: {len(filas)} capturas")
