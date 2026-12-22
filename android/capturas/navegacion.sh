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
# 0.29: el emulador con la misma hora y zona que los datos de muestra (antes la red del emulador regresaba la zona a UTC
# en algunas corridas, la lista de Recordatorios cambiaba y la escena de la Agenda fallaba sin que la app cambiara)
source "$here/reloj.sh"
fijar_reloj
adb shell settings put global anr_show_background 0   # sin avisos de «no responde» de otras apps (el emulador es lento)
# el lanzador del emulador se traba y su aviso tapa a Aurora (y se come los toques): se apaga, como en emulador.sh
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
sleep 20   # que el teléfono termine de arrancar
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
adb shell settings put secure show_ime_with_hard_keyboard 1   # que el teclado de verdad aparezca (cambia la altura)

export HUB_SHOW_FILE=/tmp/hub_show
: > "$HUB_SHOW_FILE"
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
# app recién instalada: sin conversación (así aparece la bienvenida con su atajo) y con la dirección del hub
fresh_app() {
  adb shell pm clear com.aurora >/dev/null
  for p in RECORD_AUDIO READ_CALENDAR WRITE_CALENDAR POST_NOTIFICATIONS; do adb shell pm grant com.aurora android.permission.$p || true; done
  adb shell "run-as com.aurora mkdir -p shared_prefs"
  adb shell "cat /data/local/tmp/aurora.xml | run-as com.aurora sh -c 'cat > shared_prefs/aurora.xml'"
}
fresh_app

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
  last="$verdict"; lastpage="$page"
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

# la ventana donde está el deslizador ahora (la última línea «reposo» del registro)
page_now() { adb logcat -d -s AuroraPager:I | grep reposo | tail -n 1 | sed -n 's/.*pagina=\([0-9]*\).*/\1/p'; }

# vuelve a una ventana con deslizamientos sencillos y lentos (para repetir un paso desde donde empezó)
back_to() {
  local want="$1" p k
  for k in 1 2 3 4 5 6; do
    p=$(page_now); [ -z "$p" ] || [ "$p" = "$want" ] && return 0
    if [ "$p" -lt "$want" ]; then left 400; else right 400; fi
    sleep 1.6
  done
}

# un paso: hace el gesto y revisa; si adb lo mandó sin movimiento (no mide nada), regresa a la ventana donde empezó el paso
# y lo repite una vez. 0.29: antes lo repetía desde donde había quedado, y «dos rápidos» repetidos desde Hoy acababan en la
# última ventana (y el paso siguiente fallaba también, aunque la app hiciera lo correcto)
go() {
  local want="$1" note="$2"; shift 2
  local from; from=$(page_now)
  "$@"; check "$want" "$note"
  if [[ "$last" == nulo* ]]; then
    [ -n "$from" ] && back_to "$from"
    seen=$(adb logcat -d -s AuroraPager:I | grep -vc 'reposo\|beginning of')
    "$@"; check "$want" "$note (repetido)"
  fi
}

# 0.29: la altura de una fila de recordatorio en la pantalla, buscada en la captura (la barrita lila de color de cada fila,
# a la izquierda). Antes era fija (y=2100) y, según lo que hubiera vencido, caía en un botón y no en una fila.
reminder_row_y() {
  adb exec-out screencap -p > /tmp/now.png
  python3 - <<'PY3'
from PIL import Image
im = Image.open("/tmp/now.png").convert("RGB")
w, h = im.size
runs, start = [], None
for y in range(int(h * 0.45), int(h * 0.88)):
    hit = False
    for x in range(int(w * 0.16), int(w * 0.21)):
        r, g, b = im.getpixel((x, y))
        if b > 170 and r > 100 and g < 150 and b - g > 60 and b >= r:
            hit = True; break
    if hit and start is None: start = y
    if not hit and start is not None:
        if y - start > 40: runs.append((start, y))
        start = None
print((runs[-1][0] + runs[-1][1]) // 2 if runs else 2100)
PY3
}

start_scene() {
  scene="$1"; step=0; seen=0
  adb shell am force-stop com.aurora
  adb logcat -c
  adb shell am start -n com.aurora/.MainActivity >/dev/null
  for i in $(seq 1 40); do [ -n "$(send_button)" ] && break; sleep 2; done
  # el botón también puede «verse» en los destellos de la entrada: se espera además a que el deslizador quede en el Chat
  # y a que la entrada se retire (si no, los primeros toques se los queda la entrada)
  for i in $(seq 1 30); do adb logcat -d -s AuroraPager:I | grep -q 'reposo index=1 ' && break; sleep 1; done
  sleep 4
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
go 2 "izquierda" left
go 3 "izquierda" left
go 4 "izquierda" left
go 4 "izquierda en la última" left
go 3 "derecha" right
go 2 "derecha" right
go 1 "derecha" right
go 0 "derecha" right
go 1 "izquierda" left
end_scene

# 2. deslizamientos cortos y lentos: 12 % se queda, 30 % pasa
start_scene cortos
go 1 "12% lento" swipe 700 550 700
go 2 "30% lento" swipe 750 400 700
go 1 "30% lento de regreso" swipe 400 750 700
go 1 "golpe corto rápido de 4%" swipe 650 600 120
end_scene

# 3. golpes rápidos seguidos (sin esperar a que termine la animación; 160 ms: con menos, el emulador cargado a veces
# entrega el toque sin ningún movimiento intermedio)
two_left() { left 160; left 160; }
three_right() { right 160; right 160; right 160; }
four_left() { left 160; left 160; left 160; left 160; }
start_scene rapidos
go 3 "dos rápidos a la izquierda" two_left
go 0 "tres rápidos a la derecha" three_right
go 4 "cuatro rápidos a la izquierda" four_left
end_scene

# 4. un segundo deslizamiento lento, o un toque, empezado durante la animación del primero
over_slow() { left 160; swipe 800 450 500; }
# 0.27: el toque va arriba (el saludo de Hoy, que no se toca): a media pantalla ahora hay mosaicos que abren la Agenda,
# y un toque que cae después de la animación los abriría con razón
over_tap() { right 160; adb shell input swipe 600 470 601 470 60; }
start_scene encima
go 3 "lento encima de la animación" over_slow
go 2 "toque encima de la animación" over_tap
end_scene

# 5. con el teclado abierto (al cambiar de ventana se esconde y la pantalla cambia de alto)
start_scene teclado
adb shell input tap 300 2588; sleep 2
adb exec-out screencap -p > "$out/teclado-abierto.png"
go 2 "izquierda con teclado" left
go 3 "a la Agenda" left
go 4 "izquierda" left
go 3 "derecha" right
go 2 "derecha" right
go 1 "derecha al chat" right
end_scene

# 6. Aurora abre una ventana sola (el hub de prueba contesta «¿Qué me escribieron?» abriendo Hoy) y a los 5.5 s vuelve al
# chat, salvo que la toques. El atajo de la bienvenida lo envía (escribir con adb no siempre llega al campo).
ask() { adb shell input tap 610 1491; }
# 6a. deslizar mientras Aurora va escribiendo su respuesta línea por línea (el chat va bajando solo)
fresh_app; start_scene escribe
ask; sleep 2.4; go 2 "deslizar mientras Aurora escribe su respuesta" left 300
end_scene
echo "¿Qué me escribieron?=today" > "$HUB_SHOW_FILE"
fresh_app; start_scene aurora
ask; check 2 "Aurora abre Hoy" 5
check 1 "vuelve sola al chat" 6
end_scene
fresh_app; start_scene aurora-desliza
ask; sleep 3.2; go 1 "deslizar al chat mientras está abierta" right
check 1 "no se mueve sola después" 6
end_scene
fresh_app; start_scene aurora-agenda
ask; sleep 3.2; go 3 "deslizar a la Agenda mientras está abierta" left
check 3 "no la regresa al chat" 6
end_scene

# 7. dentro de la Agenda. El deslizador va de x=55 a x=1165 (márgenes de 20 dp); barra inferior a y≈2582 (emulador con
# navegación por gestos). 0.27: cinco pestañas de 222 px (Calendario, Recordatorios, Pendientes, Compras, Notas): los
# centros quedan en x = 166, 388, 610, 832 y 1054. Los gestos sobre algo que también se desliza van lentos (600 ms) para que adb mande suficientes
# movimientos: así es un dedo de verdad.
start_scene agenda
go 3 "a la Agenda" two_left
adb shell input tap 388 2582; sleep 2; shot_note recordatorios
row=$(reminder_row_y); echo "fila de recordatorio en y=$row"
go 3 "fila de recordatorio, poquito (la fila se queda con el gesto)" adb shell input swipe 450 "$row" 650 "$row" 300
go 2 "desde la orilla izquierda sobre una fila (cambia de ventana)" adb shell input swipe 90 "$row" 950 "$row" 600
go 3 "de regreso a la Agenda" left
adb shell input tap 610 2582; sleep 2; shot_note pendientes
go 4 "sobre los filtros, que caben en la pantalla (cambia de ventana)" adb shell input swipe 1000 1015 200 1015 600
go 3 "de regreso" right
adb shell input tap 880 654; sleep 2; shot_note tablero
go 3 "tablero: mueve las columnas" adb shell input swipe 1000 1500 300 1500 600
for k in 1 2 3; do adb shell input swipe 1000 1500 300 1500 600; sleep 1.6; [ "$(adb logcat -d -s AuroraPager:I | grep reposo | tail -n 1 | sed -n 's/.*pagina=\([0-9]*\).*/\1/p')" = 4 ] && break; done
check 4 "tablero al final: el siguiente deslizamiento cambia de ventana" 0.5
end_scene

kill $hub 2>/dev/null
echo "--- resultados ---"; column -t -s $'\t' "$out/resultados.tsv"
fails=$(grep -c 'FALLA' "$out/resultados.tsv")
echo "fallas: $fails"
# 0.29: el trabajo queda en rojo si algo falló (no frena el APK: en el flujo tiene continue-on-error)
[ "$fails" -eq 0 ]
