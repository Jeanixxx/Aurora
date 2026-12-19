"""Junta los índices que dejaron las pruebas (indices/*.json) en un README.md con todas las capturas.

Uso: python3 indice.py <carpeta de capturas> [rama] [commit]
El README queda junto a las imágenes, así GitHub lo muestra con las fotos en la rama «capturas».
"""
import json
import os
import sys
from datetime import datetime, timezone

out = sys.argv[1]
branch = sys.argv[2] if len(sys.argv) > 2 else ""
commit = sys.argv[3] if len(sys.argv) > 3 else ""

entries = []
folder = os.path.join(out, "indices")
for name in sorted(os.listdir(folder)) if os.path.isdir(folder) else []:
    if name.endswith(".json"):
        with open(os.path.join(folder, name), encoding="utf-8") as f:
            entries += json.load(f)
entries = [e for e in entries if os.path.exists(os.path.join(out, e["file"]))]

version = ""
gradle = os.path.join(os.path.dirname(__file__), "..", "app", "build.gradle.kts")
if os.path.exists(gradle):
    for line in open(gradle, encoding="utf-8"):
        if "versionName" in line and '"' in line:
            version = line.split('"')[1]

order = ["Chat", "Modo coche", "Hoy", "Agenda", "Hojas, tarjetas y avisos", "Lo que sé de ti", "Ajustes", "Sin conexión", "Animaciones"]
groups = {}
for e in entries:
    groups.setdefault(e["group"], []).append(e)

stamp = datetime.now(timezone.utc).strftime("%Y-%m-%d %H:%M UTC")
lines = [
    "# Capturas de Aurora",
    "",
    f"App {version} · rama `{branch}` · commit `{commit[:7]}` · dibujadas el {stamp}.",
    "",
    "Dibujadas con Android real en la JVM (Robolectric, modo NATIVE) a 1220 × 2712 px, el tamaño del Motorola Edge 70 Fusion,",
    "con datos de muestra inventados. «noche» es la apariencia Aurora boreal (la de siempre); «dia», Como el teléfono en modo claro.",
    "Diferencias con el teléfono: sin sombras de elevación (el dibujo es por software), sin barra de estado ni de navegación,",
    "fuentes de Android estándar (Roboto/Noto) en vez de las de Motorola, y sin eventos del calendario del teléfono ni saldo de Ábaco.",
    "",
    "Cómo se hacen y cómo verlas: `docs/capturas.md` en la rama main.",
    "",
]
for g in sorted(groups, key=lambda g: order.index(g) if g in order else 99):
    lines += [f"## {g}", ""]
    items = groups[g]
    if g == "Animaciones":
        for e in items:
            base = e["file"][:-4]
            lines += [f"### {e['title']}", "", f"`{e['file']}` ({e.get('frames', '?')} cuadros, uno cada {e.get('step_ms', 50)} ms)", "",
                      f"<img src=\"{e['file']}\" width=\"300\"> <img src=\"{base}-tira.png\" width=\"100%\">", ""]
        continue
    # misma pantalla de noche y de día, lado a lado
    by_name = {}
    for e in items:
        key = os.path.basename(e["file"])
        by_name.setdefault(key, {})[e["theme"]] = e
    for key, pair in by_name.items():
        e = pair.get("noche") or pair.get("dia")
        lines += [f"### {e['title']}", ""]
        cells = []
        for theme in ("noche", "dia"):
            if theme in pair:
                cells.append(f"<a href=\"{pair[theme]['file']}\"><img src=\"{pair[theme]['file']}\" width=\"300\" alt=\"{theme}\"></a>")
        lines += [" ".join(cells), "", " · ".join(f"`{pair[t]['file']}`" for t in ("noche", "dia") if t in pair), ""]

with open(os.path.join(out, "README.md"), "w", encoding="utf-8") as f:
    f.write("\n".join(lines) + "\n")
with open(os.path.join(out, "lista.txt"), "w", encoding="utf-8") as f:
    for e in entries:
        f.write(f"{e['file']}\t{e['group']}\t{e['title']}\n")
print(f"Índice: {len(entries)} capturas")
