# Aurora

Asistente personal por voz con Claude. Hub en Python (`hub/`) y app Android (`android/`).
Empieza por `AGENTS.md` (resumen, reglas y comandos) y `docs/README.md` (índice de toda la documentación).
El mapa técnico está en `docs/ARCHITECTURE.md` y lo que trajo cada versión en `docs/HISTORIAL.md`.


## Actualizar todo (un comando)
En PowerShell, desde la carpeta `Aurora`: `.\actualizar.ps1` baja la última versión, reinicia el hub y descarga el APK
(lo instala solo si el teléfono está conectado con `adb`). `-ConAbaco` también actualiza Ábaco; `-SinTelefono` solo el hub.
Para que el hub se actualice solo: `.\hub\install-actualizaciones.ps1` una vez (`-Remove` lo apaga).
El APK más reciente siempre está en https://github.com/jeanixxx/aurora/releases/download/ultima/aurora.apk (ábrelo en el teléfono).

## Arrancar el hub (más fácil)
¿PC nueva? Primero crea el entorno de Python (`hub/.venv`) con los seis pasos de `hub/README.md`, «PC nueva».
1. En `hub/`: copia `.env.example` como `.env` y llena `AURORA_TOKEN` (8+ caracteres, sin acentos) y `ANTHROPIC_API_KEY`. El `.env` no se sube a GitHub.
2. En PowerShell, desde `hub/`: `.\start-hub.ps1`.
   (Opcional) Para que arranque solo al iniciar Windows: `.\install-autostart.ps1`.
3. Para ver cómo quedó configurado: `GET /status` (con tu contraseña).
