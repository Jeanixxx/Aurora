#!/usr/bin/env bash
# Corre Aurora (APK de prueba, debug) en el emulador de GitHub contra el hub falso y graba un video y capturas de pantalla
# reales: entrada, chat, enviar un mensaje, deslizar entre ventanas y la Agenda. Uso: emulador.sh <salida> <datos de muestra>
set -uo pipefail
out="$1"; datos="$2"
here="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$out"
adb shell wm density 440   # la pantalla de 1220 × 2712 la da el emulador (-skin)
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
for p in RECORD_AUDIO READ_CALENDAR WRITE_CALENDAR POST_NOTIFICATIONS; do adb shell pm grant com.aurora android.permission.$p || true; done

python3 "$here/hub_falso.py" "$datos" 8765 2>"$out/hub.log" &
hub=$!

# dirección del hub (10.0.2.2 = la máquina que corre el emulador) y la apariencia de siempre; la contraseña es de mentira
cat > /tmp/aurora.xml <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="base">http://10.0.2.2:8765</string>
    <string name="token">muestra</string>
    <string name="look">aurora</string>
</map>
XML
adb push /tmp/aurora.xml /data/local/tmp/aurora.xml
adb shell "run-as com.aurora mkdir -p shared_prefs"
adb shell "cat /data/local/tmp/aurora.xml | run-as com.aurora sh -c 'cat > shared_prefs/aurora.xml'"
adb shell "run-as com.aurora cat shared_prefs/aurora.xml" | grep -q 10.0.2.2 && echo "ajustes listos" || echo "::warning::No pude dejar la dirección del hub en la app"

shot() { adb exec-out screencap -p > "$out/$1.png"; echo "captura $1"; }
# centro del botón de enviar (el círculo lila-rosa de abajo a la derecha), buscado en la captura
send_button() {
  adb exec-out screencap -p > /tmp/now.png
  python3 - <<'PY'
from PIL import Image
im = Image.open("/tmp/now.png").convert("RGB")
w, h = im.size
xs, ys = [], []
for y in range(int(h * 0.75), h, 3):
    for x in range(int(w * 0.6), w, 3):
        r, g, b = im.getpixel((x, y))
        if r > 200 and g < 175 and b > 170:
            xs.append(x); ys.append(y)
if xs:
    print(sum(xs) // len(xs), sum(ys) // len(ys))
PY
}
swipe_left() { adb shell input swipe 1000 1500 150 1500 220; sleep 2; }
swipe_right() { adb shell input swipe 150 1500 1000 1500 220; sleep 2; }

adb shell screenrecord --size 608x1352 --bit-rate 6000000 --time-limit 60 /sdcard/aurora.mp4 &
rec=$!
sleep 1
adb shell am start -n com.aurora/.MainActivity
sleep 4
shot entrada
sleep 6
shot chat-inicio
send=$(send_button)
if [ -n "$send" ]; then
  set -- $send
  adb shell input tap 400 "$2"; sleep 1   # el campo de texto está a la izquierda del botón, a la misma altura
  adb shell input text "Hola%sAurora"; sleep 1
  shot chat-escribiendo
  send=$(send_button); [ -n "$send" ] && adb shell input tap $send
  sleep 1; shot chat-pensando
  sleep 8; shot chat-respuesta
else
  echo "::warning::No encontré el botón de enviar en la pantalla del emulador"
fi
swipe_left; shot hoy
swipe_left; shot agenda
swipe_left; shot lo-que-se-de-ti
swipe_right; swipe_right; swipe_right; swipe_right; shot coche
swipe_left
wait $rec
adb pull /sdcard/aurora.mp4 "$out/aurora.mp4"
kill $hub 2>/dev/null
ls -la "$out"
exit 0
