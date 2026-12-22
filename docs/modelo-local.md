# Aurora sin Claude: reglas y modelo local (hub 0.32)

Si Claude no contesta (sin internet, sin saldo, el servicio caído), Aurora ya no se queda muda:

1. **Reglas** (siempre encendidas, `reglas.py`): lo sencillo se resuelve con código, al instante.
   - «Agrega leche, pan y 2 kg de tortilla a compras» → las tres a Compras (si algo se parece a lo ya anotado, pregunta).
   - «¿Qué tengo que comprar?», «mis pendientes», «mis recordatorios».
   - «Anota una nota: …», «apunta un pendiente: …».
2. **Modelo local** (si lo enciendes, `modelo_local.py`): lo que no cabe en una regla lo contesta un modelo chico en tu PC
   con llama.cpp. Solo ve siete herramientas de la agenda (anotar y leer pendientes, compras, recordatorios y notas). Lo
   que pregunta antes sigue preguntando, porque eso lo decide el código. Sus respuestas empiezan con «Con el modelo de la
   PC:», para que sepas que no te contestó Claude.
3. Si nada de eso aplica, Aurora dice que tuvo un problema con Claude, como antes.

Mensajes, llamadas, Ábaco, borrar y todo lo demás esperan a que Claude vuelva.

## Encender el modelo local (una vez, en la PC)
1. Baja llama.cpp para Windows de su página de versiones en GitHub (`ggml-org/llama.cpp`, sección *Releases*): el zip
   cuyo nombre dice `win` y `cpu`. Si tu PC tiene tarjeta de video NVIDIA, el que dice `cuda` va más rápido; con otra
   tarjeta, `vulkan`. Descomprímelo en `hub\llama` (ahí debe quedar `llama-server.exe`).
2. Baja un modelo en formato GGUF y ponlo en `hub\modelos`. Sugerencia: **Qwen3-4B-Instruct-2507**, archivo `Q4_K_M`
   (unos 2.5 GB, licencia Apache 2.0, sabe usar herramientas). Con más memoria, uno de 7 u 8 mil millones contesta
   mejor y más lento. Cada modelo trae su propia licencia: revísala en su página.
3. En PowerShell, desde `hub`: `.\start-llama.ps1`. Déjalo abierto (o ponlo en el arranque automático, como el hub).
4. En `hub\.env` agrega `AURORA_LOCAL_URL=http://127.0.0.1:8081` y reinicia el hub. `GET /status` dirá `"modelo_local": true`.

Cuánto tarda depende de tu PC: sin tarjeta de video, una respuesta corta puede tardar varios segundos. No se ha medido en
tu PC todavía. `AURORA_LOCAL_MODEL` es opcional (el nombre del modelo, si tu servidor sirve varios).

## Cómo se decide (para quien cambie el código)
- El respaldo entra solo si Claude falló **antes** de usar una herramienta o de decir algo, si el pedido no estaba mal
  formado (`BadRequestError` no es falta de Claude) y si el turno no trae texto de otra app (la pantalla). Así nada se
  hace dos veces y lo de terceros no llega a un modelo con herramientas.
- `reglas.entender` devuelve planes con herramientas del hub; `Respaldo` las corre y `a_voz` quita los números internos y
  las notas para Claude.
- `ModeloLocal` habla `/v1/chat/completions` de llama-server con `tools` (formato de OpenAI) y hasta 4 vueltas.
