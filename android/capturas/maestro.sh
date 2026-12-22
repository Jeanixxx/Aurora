#!/usr/bin/env bash
# Pruebas de pantalla con Maestro (0.27): abre la app de verdad en el emulador, contra el hub falso, y revisa lo que dice
# cada ventana (android/maestro/*.yaml). Deja maestro.xml (JUnit), capturas PNG y los registros. Complementa navegacion.sh:
# esa mide el gesto de cambiar de ventana; esta, el contenido. Uso: maestro.sh <salida> <datos de muestra>
set -uo pipefail
out="$(mkdir -p "$1" && cd "$1" && pwd)"; datos="$2"
here="$(cd "$(dirname "$0")" && pwd)"
flows="$(cd "$here/../maestro" && pwd)"
adb shell wm density 440
# los datos de muestra se hacen con la hora de México (build.gradle.kts: user.timezone); el emulador viene en UTC y, según la
# hora del día, un recordatorio de «hoy» salía vencido en la app y movía la lista (la prueba fallaba por la hora, no por la app)
adb shell cmd alarm set-timezone America/Mexico_City >/dev/null 2>&1 || { adb root >/dev/null 2>&1; adb wait-for-device; adb shell setprop persist.sys.timezone America/Mexico_City; } || true
echo "zona del emulador: $(adb shell getprop persist.sys.timezone)"
adb shell settings put global anr_show_background 0   # sin avisos de «no responde» de otras apps (el emulador es lento)
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true   # su aviso tapa a Aurora (ver emulador.sh)
sleep 20   # que el teléfono termine de arrancar
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
for p in RECORD_AUDIO READ_CALENDAR WRITE_CALENDAR POST_NOTIFICATIONS; do adb shell pm grant com.aurora android.permission.$p || true; done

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

export PATH="$PATH:$HOME/.maestro/bin"
cd "$out"   # takeScreenshot deja los PNG aquí
maestro test "$flows" --format junit --output "$out/maestro.xml" --debug-output "$out/depuracion" 2>&1 | tee "$out/maestro.log"
code=${PIPESTATUS[0]}
kill "$hub" 2>/dev/null || true
echo "maestro terminó con $code"
exit "$code"
