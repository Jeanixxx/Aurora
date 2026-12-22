#!/usr/bin/env bash
# Corre Aurora (APK de prueba, debug) en el emulador de GitHub contra el hub falso y graba un video y capturas de pantalla
# reales: entrada, chat, enviar un mensaje, deslizar entre ventanas y la Agenda. Uso: emulador.sh <salida> <datos de muestra>
set -uo pipefail
out="$1"; datos="$2"
here="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$out"
adb shell wm density 440   # la pantalla de 1220 × 2712 la da el emulador (-skin)
# los datos de muestra se hacen con la hora de México (build.gradle.kts: user.timezone); el emulador viene en UTC y, según la
# hora del día, un recordatorio de «hoy» salía vencido en la app y movía la lista (la prueba fallaba por la hora, no por la app)
adb shell cmd alarm set-timezone America/Mexico_City >/dev/null 2>&1 || { adb root >/dev/null 2>&1; adb wait-for-device; adb shell setprop persist.sys.timezone America/Mexico_City; } || true
echo "zona del emulador: $(adb shell getprop persist.sys.timezone)"
adb shell settings put global anr_show_background 0   # sin avisos de «no responde» de otras apps (el emulador es lento)
# el lanzador del emulador se traba y su aviso «isn't responding» tapa a Aurora: se apaga (solo en este emulador)
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
sleep 20   # que el teléfono termine de arrancar antes de abrir Aurora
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
# centro del botón de enviar (el círculo lila-rosa abajo a la derecha), buscado en la captura
send_button() {
  adb exec-out screencap -p > /tmp/now.png
  python3 - "${1:-0.86}" <<'PY'
import sys
from PIL import Image
im = Image.open("/tmp/now.png").convert("RGB")
w, h = im.size
xs, ys = [], []
for y in range(int(h * float(sys.argv[1])), h, 2):
    for x in range(int(w * 0.78), w, 2):
        r, g, b = im.getpixel((x, y))
        if r > 170 and b > 190 and g < 170 and r - g > 60:
            xs.append(x); ys.append(y)
if len(xs) > 40:
    print(sum(xs) // len(xs), sum(ys) // len(ys))
PY
}
swipe_left() { adb shell input swipe 1000 1500 150 1500 220; sleep 2; }
swipe_right() { adb shell input swipe 150 1500 1000 1500 220; sleep 2; }

adb shell screenrecord --size 608x1352 --bit-rate 6000000 --time-limit 120 /sdcard/aurora.mp4 &
rec=$!
sleep 1
adb shell am start -n com.aurora/.MainActivity
sleep 3; shot entrada-1
sleep 3; shot entrada-2
# el emulador es lento: se espera a que la app muestre el chat (el botón de enviar) antes de seguir
for i in $(seq 1 30); do [ -n "$(send_button)" ] && break; sleep 2; done
sleep 2
shot chat-inicio
send=$(send_button)
# Si al abrir quedó «Modo coche» a la vista con los puntos en «Chat» (pasa a veces; ver docs/capturas.md), tocar el
# punto del Chat lo acomoda. Es el segundo punto de arriba: a 1220 × 2712 y 440 dpi queda cerca de (520, 335).
for i in 1 2; do
  [ -n "$send" ] && break
  echo "::warning::El chat no está a la vista (¿Modo coche con los puntos en Chat, o un aviso del sistema?); toco el punto del Chat"
  shot al-abrir-sin-chat
  adb shell input tap 520 335; sleep 2; send=$(send_button)
done
if [ -n "$send" ]; then
  # Se toca el atajo «¿Qué me escribieron?» de la bienvenida: lo envía como mensaje (escribir con adb no siempre llega al
  # campo de texto; si el foco cae en otro botón, la barra espaciadora lo «toca»). A 1220 × 2712 y 440 dpi queda en (610, 1491).
  adb shell input tap 610 1491
  sleep 1; shot chat-pensando
  sleep 9; shot chat-respuesta
else
  echo "::warning::No encontré el chat en la pantalla del emulador"
fi
swipe_left; shot hoy
swipe_left; shot agenda
swipe_left; shot lo-que-se-de-ti
swipe_right; swipe_right; swipe_right; swipe_right; shot coche
wait $rec
adb pull /sdcard/aurora.mp4 "$out/aurora.mp4"
kill $hub 2>/dev/null
echo "--- hub falso ---"; tail -n 30 "$out/hub.log"
ls -la "$out"
exit 0
