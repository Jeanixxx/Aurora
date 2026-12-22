#!/usr/bin/env bash
# Reloj fijo del emulador (0.29). Se usa con `source` desde navegacion.sh y maestro.sh.
#
# Por qué: los datos de muestra (Muestra.kt) se arman alrededor de «ahora», y lo que sale en Recordatorios (vencidos, hechos,
# lo que sigue) depende de la hora. Antes, el emulador traía la zona UTC y la red del emulador se la volvía a poner aunque
# el guion pusiera la de México: según la corrida, la app veía otra hora que los datos, la lista se movía y el gesto caía
# sobre un botón en lugar de una fila (la prueba de la Agenda fallaba un día sí y otro no, sin que la app cambiara).
#
# Ahora la hora es la misma en los datos y en el emulador: AHORA (AAAA-MM-DDTHH:MM:SS, hora de México) la pone el flujo
# de GitHub una sola vez y llega a Gradle (-PcapturasAhora) y aquí. Sin AHORA se usa la hora real, como antes.
fijar_reloj() {
  adb root >/dev/null 2>&1; adb wait-for-device
  # que ni la red ni el GPS del emulador vuelvan a cambiar la hora o la zona
  adb shell settings put global auto_time 0 >/dev/null 2>&1 || true
  adb shell settings put global auto_time_zone 0 >/dev/null 2>&1 || true
  adb shell cmd alarm set-timezone America/Mexico_City >/dev/null 2>&1 || adb shell setprop persist.sys.timezone America/Mexico_City || true
  if [ -n "${AHORA:-}" ]; then
    local ms utc
    ms=$(( $(TZ=America/Mexico_City date -d "$AHORA" +%s) * 1000 ))
    utc=$(TZ=America/Mexico_City date -d "$AHORA" -u +%m%d%H%M%Y.%S)
    adb shell cmd alarm set-time "$ms" >/dev/null 2>&1 || adb shell date -u "$utc" >/dev/null 2>&1 || true
  fi
  # el modo oscuro del sistema fijo en «no»: con el salto de hora, el emulador podía cambiarlo solo a media prueba, Aurora
  # (que sigue el modo del teléfono) se rehacía y la escena seguía desde el chat (pasó una vez en la 0.29)
  adb shell cmd uimode night no >/dev/null 2>&1 || true
  echo "zona del emulador: $(adb shell getprop persist.sys.timezone | tr -d '\r') · hora del emulador: $(adb shell "date '+%Y-%m-%d %H:%M'" | tr -d '\r') · AHORA=${AHORA:-(hora real)}"
}
