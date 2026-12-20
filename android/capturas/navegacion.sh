#!/usr/bin/env bash
# Prueba de cambiar de ventana en el emulador: deslizamientos de varias largos y velocidades, golpes rápidos seguidos,
# un segundo deslizamiento durante la animación, con el teclado abierto, cuando Aurora abre una ventana sola, y en la Agenda.
# Después de cada paso lee dónde quedó el deslizador (logcat «AuroraPager», solo en el APK de prueba) y guarda la pantalla.
# Deja resultados.tsv (paso, esperado, obtenido, a medias), un video por escenario y los registros.
# Uso: navegacion.sh <salida> <datos de muestra>
set -o pipefail
out="$1"; datos="$2"
here="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$out"
adb shell wm density 440
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
for p in RECORD_AUDIO READ_CALENDAR WRITE_CALENDAR POST_NOTIFICATIONS; do adb shell pm grant com.aurora android.permission.$p || true; done
adb shell settings put secure show_ime_with_hard_keyboard 1   # que el teclado de verdad aparezca (cambia la altura)

python3 "$here/hub_falso.py" "$datos" 8765 2>"$out/hub.log" &
hub=$!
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

names=(coche chat hoy agenda sabe)
printf 'escenario\tpaso\tesperado\tobtenido\tscrollX\ta_medias\tresultado\n' > "$out/resultados.tsv"
scene=""; step=0; seen=0

send_button() {
  adb exec-out screencap -p > /tmp/now.png
  python3 - <<'PY'
from PIL import Image
im = Image.open("/tmp/now.png").convert("RGB")
w, h = im.size
xs, ys = [], []
for y in range(int(h * 0.55), h, 2):
    for x in range(int(w * 0.78), w, 2):
        r, g, b = im.getpixel((x, y))
        if r > 170 and b > 190 and g < 170 and r - g > 60:
            xs.append(x); ys.append(y)
pts = [(x, y) for x, y in zip(xs, ys) if ys and y > max(ys) - 150]   # el más bajo (no las burbujas de arriba)
if len(pts) > 40:
    print(sum(p[0] for p in pts) // len(pts), sum(p[1] for p in pts) // len(pts))
PY
}

# deslizar: x1 x2 duración(ms); a la altura media del deslizador
swipe() { adb shell input swipe "$1" 1450 "$2" 1450 "$3"; }
left() { swipe 1000 150 "${1:-250}"; }
right() { swipe 150 1000 "${1:-250}"; }

# dónde quedó (después de que el deslizador lleva 0.6 s quieto)
check() {
  local want="$1" note="$2"
  sleep "${3:-1.6}"
  step=$((step + 1))
  local line; line=$(adb logcat -d -s AuroraPager:I | grep 'reposo' | tail -n 1)
  local page scroll half
  page=$(sed -n 's/.*pagina=\([0-9-]*\).*/\1/p' <<<"$line")
  scroll=$(sed -n 's/.*scrollX=\([0-9-]*\).*/\1/p' <<<"$line")
  half=$(sed -n 's/.*mitad=\([a-z]*\).*/\1/p' <<<"$line")
  local got="?"; [ -n "$page" ] && got="${names[$page]:-?}"
  local verdict="bien"
  [ "$page" != "$want" ] && verdict="FALLA"
  [ "$half" = "true" ] && verdict="FALLA"
  # adb a veces entrega un deslizamiento corto sin ningún movimiento intermedio (un dedo de verdad siempre los tiene):
  # ese paso no mide nada
  if [ "$verdict" = "FALLA" ] && adb logcat -d -s AuroraPager:I | grep -v 'reposo\|beginning of' | tail -n +$((seen + 1)) | grep -q 'movimientos=0 dedo=-\?[0-9]\{3,\}'; then verdict="nulo (adb sin movimiento)"; fi
  printf '%s\t%s %s\t%s\t%s\t%s\t%s\t%s\n' "$scene" "$step" "$note" "${names[$want]}" "$got" "$scroll" "$half" "$verdict" >> "$out/resultados.tsv"
  adb exec-out screencap -p > "$out/$scene-$step.png"
  adb logcat -d -s AuroraPager:I | grep -v 'reposo\|beginning of' | tail -n +$((seen + 1)) | sed 's/^/    /'
  seen=$(adb logcat -d -s AuroraPager:I | grep -vc 'reposo\|beginning of')
  echo "$scene $step ($note): esperaba ${names[$want]}, quedó $got scrollX=$scroll mitad=$half -> $verdict"
}

# centro de un elemento por su descripción o su clase (uiautomator), p. ej. node 'content-desc="Enviar"'
node() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml > /tmp/ui.xml
  python3 - "$1" <<'PY2'
import re, sys
want = sys.argv[1]
xml = open("/tmp/ui.xml", encoding="utf-8", errors="replace").read()
for m in re.finditer(r"<node [^>]*>", xml):
    n = m.group(0)
    if want in n:
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if b:
            x1, y1, x2, y2 = map(int, b.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            break
PY2
}

shot_note() { adb exec-out screencap -p > "$out/$scene-$1.png"; }

start_scene() {
  scene="$1"; step=0; seen=0
  adb shell am force-stop com.aurora
  adb logcat -c
  adb shell am start -n com.aurora/.MainActivity >/dev/null
  for i in $(seq 1 40); do [ -n "$(send_button)" ] && break; sleep 2; done
  sleep 2
  adb exec-out screencap -p > "$out/$scene-0.png"
  adb shell screenrecord --size 608x1352 --bit-rate 4000000 --time-limit 170 "/sdcard/$scene.mp4" &
  rec=$!
  sleep 3   # el grabador arranca pesado en el emulador; sin esto los primeros toques llegan sin movimiento
}

end_scene() {
  sleep 1
  adb shell pkill -INT screenrecord || true
  wait "$rec" 2>/dev/null
  sleep 1
  adb pull "/sdcard/$scene.mp4" "$out/$scene.mp4" >/dev/null 2>&1 || true
  adb logcat -d -s AuroraPager:I > "$out/$scene.log"
}

type_and_send() {
  # campo y botón Enviar donde quedan con el teclado cerrado (pantalla 1220 × 2712, 440 dpi); uiautomator no sirve aquí
  # porque la esfera se anima sin parar y nunca queda «quieta» para él
  adb shell input tap 300 2588; sleep 1.5
  adb shell input text "$1"; sleep 0.8
  adb exec-out screencap -p > "$out/$scene-escrito.png"
  adb shell input keyevent 111; sleep 1   # baja el teclado
  adb shell input tap 1081 2588
}

# 1. deslizar normal por todas las ventanas y de regreso
start_scene normal
left;  check 2 "izquierda"
left;  check 3 "izquierda"
left;  check 4 "izquierda"
left;  check 4 "izquierda en la última"
right; check 3 "derecha"
right; check 2 "derecha"
right; check 1 "derecha"
right; check 0 "derecha"
left;  check 1 "izquierda"
end_scene

# 2. deslizamientos cortos y lentos: 12 % se queda, 30 % pasa
start_scene cortos
swipe 700 550 700;  check 1 "12% lento"
swipe 750 400 700;  check 2 "30% lento"
swipe 400 750 700;  check 1 "30% lento de regreso"
swipe 650 600 120;  check 1 "golpe corto rápido de 4%"
end_scene

# 3. golpes rápidos seguidos (sin esperar a que termine la animación)
start_scene rapidos
# (160 ms: con menos, el emulador cargado a veces entrega el toque sin ningún movimiento intermedio)
left 160; left 160; check 3 "dos rápidos a la izquierda"
right 160; right 160; right 160; check 0 "tres rápidos a la derecha"
left 160; left 160; left 160; left 160; check 4 "cuatro rápidos a la izquierda"
end_scene

# 4. un segundo deslizamiento lento empezado durante la animación del primero
start_scene encima
left 160; swipe 800 450 500; check 3 "lento encima de la animación"
right 160; adb shell input swipe 600 1450 601 1450 60; check 2 "toque encima de la animación"
end_scene

# 5. con el teclado abierto (al cambiar de ventana se esconde y la pantalla cambia de alto)
start_scene teclado
send=$(send_button); set -- $send
adb shell input tap $(( $1 * 30 / 100 )) "$2"; sleep 2
adb exec-out screencap -p > "$out/teclado-abierto.png"
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml > "$out/teclado-abierto.xml"
adb shell dumpsys input_method | grep -E "mServedView|mCurrentFocus|mInputShown" | head -5
left;  check 2 "izquierda con teclado"
left;  check 3 "a la Agenda"
left;  check 4 "izquierda"
right; check 3 "derecha"
right; check 2 "derecha"
right; check 1 "derecha al chat"
end_scene

# 6. Aurora abre una ventana sola y luego vuelve al chat
start_scene aurora
type_and_send "Abre%shoy"
check 2 "Aurora abre Hoy" 3
check 1 "vuelve sola al chat" 6
type_and_send "Abre%shoy"
sleep 3.2; right; check 1 "deslizar al chat mientras está abierta"
check 1 "no se mueve sola después" 6
type_and_send "Abre%shoy"
sleep 3.2; left; check 3 "deslizar a la Agenda mientras está abierta"
check 3 "no la regresa al chat" 6
end_scene

# 7. dentro de la Agenda. El deslizador va de x=55 a x=1165 (márgenes de 20 dp); barra inferior a y≈2582 (emulador con
# navegación por gestos). Recordatorios: filas que se deslizan (Hecho / Borrar).
start_scene agenda
left; left; check 3 "a la Agenda"
adb shell input tap 470 2582; sleep 2; shot_note recordatorios
adb shell input swipe 450 2100 650 2100 300; check 3 "fila de recordatorio, poquito (la fila se queda con el gesto)"
adb shell input swipe 90 2100 950 2100 250; sleep 0.3; check 2 "desde la orilla izquierda sobre una fila (cambia de ventana)"
left; check 3 "de regreso a la Agenda"
adb shell input tap 745 2582; sleep 2; shot_note pendientes
adb shell input swipe 1000 1014 200 1014 250; check 4 "sobre los filtros, que caben en la pantalla (cambia de ventana)"
right; check 3 "de regreso"
adb shell input tap 880 654; sleep 2; shot_note tablero
adb shell input swipe 1000 1500 200 1500 300; check 3 "tablero: mueve las columnas"
adb shell input swipe 1000 1500 200 1500 300; check 3 "tablero: más columnas"
adb shell input swipe 1000 1500 200 1500 300; adb shell input swipe 1000 1500 200 1500 300; check 4 "tablero al final: cambia de ventana"
end_scene

kill $hub 2>/dev/null
echo "--- resultados ---"; column -t -s $'\t' "$out/resultados.tsv"
fails=$(grep -c 'FALLA' "$out/resultados.tsv")
echo "fallas: $fails"
exit 0
