# Aurora: app Android

Se compila en GitHub Actions (`.github/workflows/android.yml`): descarga el artefacto `aurora-debug-apk` del último flujo en verde, extrae el ZIP e instala `app-debug.apk` (se instala encima de la anterior; firma fija en `debug.keystore`).

## Primer uso
1. Abre Aurora, acepta micrófono, calendario y notificaciones.
2. Toca el botón de conexiones (arriba a la derecha) y en "Hub de Aurora" escribe la contraseña (`AURORA_TOKEN`); la dirección ya viene con el nombre Tailscale del hub (`http://desktop-kjg0e0q:8765`).
3. "Notificaciones": da el acceso (Android puede pedir antes permitir "configuración restringida" en Info de la app, menú de tres puntos).
4. "Voz de Aurora": prueba la voz y cambia a otra si hay varias en español; descarga más desde los ajustes de voz de Android.
5. "Palabra «Aurora»": pega la clave de Picovoice, elige tu archivo `.ppn` y enciende el modo coche.

Mapa completo, rutas y reglas: `docs/ARCHITECTURE.md`.
