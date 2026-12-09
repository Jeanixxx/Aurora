# Aurora

Asistente personal por voz con Claude. Hub en Python (`hub/`) y app Android (`android/`).
Empieza por `docs/ARCHITECTURE.md`; los diseños y planes están en `docs/superpowers/`, y la última auditoría en `docs/superpowers/audits/`.


## Arrancar el hub (más fácil)
1. En `hub/`: copia `.env.example` como `.env` y llena `AURORA_TOKEN` (8+ caracteres, sin acentos) y `ANTHROPIC_API_KEY`. El `.env` no se sube a GitHub.
2. En PowerShell, desde `hub/`: `.\start-hub.ps1`.
   (Opcional) Para que arranque solo al iniciar Windows: `.\install-autostart.ps1`.
3. Para ver cómo quedó configurado: `GET /status` (con tu contraseña).
