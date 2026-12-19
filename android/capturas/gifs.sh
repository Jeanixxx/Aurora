#!/usr/bin/env bash
# Convierte los cuadros de cada animación (animaciones/<nombre>/f0000.png…) en <nombre>.gif y una tira de 8 cuadros
# (<nombre>-tira.png). Luego borra los cuadros para que la rama «capturas» no crezca de más.
set -euo pipefail
out="$1"
shopt -s nullglob
for dir in "$out"/animaciones/*/; do
  name=$(basename "$dir")
  n=$(ls "$dir" | grep -c '^f[0-9]*\.png$' || true)
  [ "$n" -gt 0 ] || continue
  step=$(python3 - "$out" "$name" <<'PY'
import json, sys, glob, os
out, name = sys.argv[1], sys.argv[2]
for f in glob.glob(os.path.join(out, "indices", "*.json")):
    for e in json.load(open(f, encoding="utf-8")):
        if e.get("file") == f"animaciones/{name}.gif":
            print(e.get("step_ms", 50)); sys.exit()
print(50)
PY
)
  fps=$(( 1000 / step ))
  ffmpeg -loglevel error -y -framerate "$fps" -i "$dir/f%04d.png" \
    -vf "scale=360:-1:flags=lanczos,split[a][b];[a]palettegen=stats_mode=diff[p];[b][p]paletteuse=dither=bayer:bayer_scale=4" \
    "$out/animaciones/$name.gif"
  k=$(( (n + 7) / 8 )); [ "$k" -ge 1 ] || k=1
  ffmpeg -loglevel error -y -framerate "$fps" -i "$dir/f%04d.png" \
    -vf "select='not(mod(n\,$k))',scale=200:-1:flags=lanczos,tile=8x1:padding=6:color=0x14111F" -frames:v 1 \
    "$out/animaciones/$name-tira.png"
  rm -rf "$dir"
  echo "GIF: $name ($n cuadros a $fps cuadros/s)"
done
