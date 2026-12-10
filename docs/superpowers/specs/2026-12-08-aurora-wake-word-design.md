# Aurora: palabra de activación "Aurora" (modo coche) — diseño

Fecha: 2026-12-08 · Estado: **histórico, implementado**. Hoy el detector por defecto es Vosk (sin cuenta); Porcupine queda como opción si hay clave y `.ppn`. Ver `docs/ARCHITECTURE.md`. · Enfoque elegido entonces: **A (Porcupine local)**

## Intención y porqué
El usuario quiere hablarle a Aurora **sin tocar el teléfono**, sobre todo manejando mientras escucha Spotify.
Hoy solo hay botón 🎤 en pantalla. Meta: decir "Aurora", oír un tono, pedir algo, oír la respuesta, y que la música vuelva sola.

## Metas
- Detectar "Aurora" localmente (sin mandar audio a ningún lado mientras no se active).
- Flujo completo manos libres: palabra → tono → petición → hub → respuesta hablada → vuelve a escuchar.
- Spotify baja de volumen mientras Aurora habla y se recupera después.
- Encendido/apagado manual con un botón grande y una notificación fija (el usuario lo enciende al subir al coche).
- Confirmaciones de respuestas a WhatsApp ("sí") funcionan igual por voz (ya existen en el hub: la siguiente frase se trata como confirmación).

## No-metas
- Arranque automático al conectarse al Bluetooth del coche (Android 14 no permite iniciar micrófono en segundo plano).
- Cuerpo del cuarto, domótica, recordatorios hablados (proyectos aparte).
- Reconocer la voz de una persona concreta.

## Anti-metas (sería un fracaso aunque "funcione")
- Que la música del coche suene como llamada (Bluetooth en modo llamada).
- Que Aurora se active con la música/canciones cada pocos minutos.
- Que el teléfono se quede sin batería en un trayecto normal.
- Que Aurora hable sin que el usuario la haya llamado.

## Restricciones
- Android 14 (targetSdk 34): servicio en primer plano con tipo `microphone`, que debe arrancarse con la app visible, con notificación fija. Permiso `FOREGROUND_SERVICE_MICROPHONE`.
- Un solo dueño del micrófono a la vez: el detector se detiene mientras `SpeechRecognizer` escucha y se reanuda después.
- Motor de palabra: Porcupine (Picovoice) requiere **AccessKey gratis** y un archivo `.ppn` entrenado para "Aurora" en español desde su consola. El usuario los crea; yo no puedo.
- Todo el Kotlin solo se verifica por compilación en CI; no hay dispositivo aquí.

## Enfoques considerados
- **A) Porcupine local (ELEGIDO).** Preciso con ruido, poca batería. Costo: cuenta gratis, entrenar palabra, depender de su SDK.
- B) Vosk offline limitado a una palabra: sin cuenta, pero más batería y más falsos positivos. **Respaldo** si A falla con "Aurora".
- C) Botón físico/en pantalla sin palabra: no cumple lo pedido; queda como botón de emergencia en la pantalla del modo coche.
- Descartado: reconocedor de Google escuchando todo el tiempo (se corta, "bip", batería).

## Diseño
**Piezas nuevas (Android, `com.aurora`):**
1. `WakeWordEngine` (interfaz: `start(onWake)`, `stop()`), con `PorcupineWakeWord` como implementación. Aísla el motor para poder cambiarlo por Vosk sin tocar el resto.
2. `CarVoiceService` (ya existe vacío): servicio en primer plano. Máquina de estados: `ESCUCHANDO_PALABRA → ESCUCHANDO_PETICION → PENSANDO → HABLANDO → ESCUCHANDO_PALABRA`. Cada estado actualiza el texto de la notificación fija ("Di «Aurora»", "Te escucho…", "Pensando…").
3. `AudioFocusHelper`: pide foco con `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` (Spotify baja el volumen) al hablar/escuchar y lo suelta al terminar. Atributos de audio de tipo asistente.
4. `VoiceTurn` (lógica compartida con `MainActivity`): reconocimiento de la petición (es-MX, preferir offline), envío a `POST /utterance`, lectura con TTS. Se extrae de `MainActivity` para no duplicar; la pantalla principal sigue funcionando igual.
5. Pantalla/sección "Modo coche" en `MainActivity`: botón grande Encender/Apagar, estado actual, campo de **AccessKey** y selector del archivo `.ppn` (se copia al almacenamiento interno de la app, así ni la clave ni el modelo van al repositorio).

**Flujo de un turno:** detector oye "Aurora" → detiene el detector → tono corto → foco de audio (ducking) → `SpeechRecognizer` (tiempo máximo ~8 s de silencio) → `POST /utterance` → TTS de la respuesta → suelta foco → reanuda detector.

**Decisiones mías (corregibles):**
- Micrófono del teléfono, **no** se fuerza el micrófono Bluetooth del coche (evita el modo llamada). Requiere el teléfono en un soporte cerca.
- Si el hub no responde o hay error: Aurora lo dice en voz alta en una frase corta y vuelve a escuchar la palabra.
- Sensibilidad del detector ajustable en la sección Modo coche (valor inicial medio), porque no puedo probarla con música real.
- Sin audio guardado ni enviado antes de la palabra. Después de la palabra, el audio de la petición lo procesa el reconocedor de voz de Google del teléfono, igual que el botón 🎤 de hoy.
- Si Android detiene el servicio o el micrófono es tomado por una llamada, el servicio se apaga y lo avisa en la notificación; no se reinicia solo.

**Pruebas:** la lógica de la máquina de estados y el manejo de errores se escriben detrás de interfaces (`WakeWordEngine`, reconocedor, hablante, foco) y se prueban con pruebas unitarias JVM con dobles falsos (corren en CI). Compilar el APK en CI valida el resto. La prueba real (detección con música, ducking, batería) la hace el usuario en el coche; se entrega una lista corta de comprobación.

## Riesgos conocidos / por verificar
- Límites exactos del plan gratis de Picovoice (caducidad de la palabra entrenada, validación de la AccessKey con internet). Se verifica al implementar; si no sirve, se pasa a B.
- Falsos positivos con música cantada en español.
- Fabricantes (Motorola) que matan servicios en segundo plano: ya se pidió "sin restricciones" de batería.

## Lo que queda al constructor
Nombres de clases internas, textos exactos de notificación, tono de aviso, versión del SDK de Porcupine, y la forma exacta de las pruebas unitarias.

## Pasos manuales del usuario (después de construir)
1. Crear cuenta gratis en Picovoice, copiar la AccessKey.
2. Entrenar la palabra "Aurora" (español, plataforma Android) y descargar el `.ppn`.
3. En la app: Modo coche → pegar AccessKey → elegir el `.ppn` → Encender.
