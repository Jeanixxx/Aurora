# Aurora: app Android

Se compila en GitHub Actions (`.github/workflows/android.yml`) y se publica en https://github.com/jeanixxx/aurora/releases/download/ultima/aurora.apk. Es el APK `release`, firmado con la llave propia de Aurora (secretos `AURORA_KEYSTORE_B64` y `AURORA_KEYSTORE_PASSWORD`; el original vive fuera del repo, en `C:\Users\rosas\Aurora-llaves`). Huella SHA-256 del certificado, la que Eureka necesita: `5B:A7:34:97:A8:C3:DE:DD:A9:41:61:04:2D:FA:51:06:A4:83:33:2D:98:D7:DD:0B:32:BC:EE:63:E3:B1:38:5C`.

## Primer uso
1. Abre Aurora, acepta micrófono, calendario y notificaciones.
2. Toca el botón de conexiones (arriba a la derecha) y en "Hub de Aurora" escribe la contraseña (`AURORA_TOKEN`); la dirección ya viene con el nombre Tailscale del hub (`http://desktop-kjg0e0q:8765`).
3. "Notificaciones": da el acceso (Android puede pedir antes permitir "configuración restringida" en Info de la app, menú de tres puntos).
4. "Voz de Aurora": prueba la voz y cambia a otra si hay varias en español; descarga más desde los ajustes de voz de Android.
5. "Palabra «Aurora»": toca "Descargar la voz de la palabra" (40 MB, una vez, sin cuenta) y enciende el modo coche. Opcional, más preciso: clave de Picovoice + archivo `.ppn` (si están, tienen prioridad sobre Vosk).

Mapa completo, rutas y reglas: `docs/ARCHITECTURE.md`.
