#!/usr/bin/env bash
# Corre Aurora (APK de prueba, debug) en el emulador de GitHub contra el hub falso y graba un video y capturas de pantalla
# reales: entrada, chat, enviar un mensaje, deslizar entre ventanas y la Agenda. Uso: emulador.sh <salida> <datos de muestra>
set -uo pipefail
out="$1"; datos="$2"
here="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$out"
adb shell wm size 1220x2712
adb shell wm density 440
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
# centro de un elemento de la pantalla (por su descripción o su clase), con uiautomator
where() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb exec-out cat /sdcard/ui.xml > /tmp/ui.xml
  python3 - "$1" <<'PY'
import re, sys
want = sys.argv[1]
xml = open("/tmp/ui.xml", encoding="utf-8").read()
for node in re.findall(r"<node [^>]*>", xml):
    if f'content-desc="{want}"' in node or f'class="{want}"' in node:
        a, b, c, d = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        print((a + c) // 2, (b + d) // 2); break
PY
}
swipe_left() { adb shell input swipe 1000 1500 150 1500 220; sleep 2; }
swipe_right() { adb shell input swipe 150 1500 1000 1500 220; sleep 2; }

adb shell screenrecord --size 608x1352 --bit-rate 6000000 --time-limit 45 /sdcard/aurora.mp4 &
rec=$!
sleep 1
adb shell am start -n com.aurora/.MainActivity
sleep 7
shot chat-inicio
box=$(where android.widget.EditText)
if [ -n "$box" ]; then
  adb shell input tap $box; sleep 1
  adb shell input text "Hola%sAurora"; sleep 1
  adb shell input keyevent 111   # cierra el teclado
  send=$(where Enviar); [ -n "$send" ] && adb shell input tap $send
  sleep 2; shot chat-pensando
  sleep 7; shot chat-respuesta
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
