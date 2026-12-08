> **Nota (2026-12-08):** este es el diseño original. Lo vigente está en `docs/ARCHITECTURE.md` y en los diseños posteriores. Cambios: el calendario es el del teléfono (`PhoneCalendar`) y Google Workspace va por `GoogleConnector`; la domótica y el cuerpo del cuarto están fuera de alcance hasta que existan; la voz del teléfono es `AuroraVoice`/`AuroraEars`.

# Aurora — Diseño

Fecha: 2026-12-07 · Estado: borrador para aprobación

## Intención y porqué

Aurora es un asistente personal de una sola persona, con voz, que entiende peticiones en lenguaje natural (IA: Claude), funciona en el celular Android (incluso conduciendo) y tiene un cuerpo físico en el cuarto. Está en etapa inicial; este documento cubre la primera versión.

## Metas (v1)

1. Conversar por voz y entender peticiones en lenguaje natural.
2. Leer mensajes de WhatsApp y las demás notificaciones del celular.
3. Responder mensajes **solo con el texto que el usuario indica** (Aurora puede pulirlo; el contenido lo manda el usuario).
4. Alarmas y recordatorios, de corto y largo plazo.
5. Agendar citas en el calendario.
6. Activación por sonido/palabra, en el cuarto y en el coche.
7. Dejar preparado (sin activar) el control de domótica.

## No metas

- Respuestas automáticas a mensajes (descartadas por ahora).
- Domótica real (aún no hay dispositivos).
- Robot que se mueve por el cuarto.
- iPhone u otras plataformas móviles.

## Anti-metas (sería un fracaso aunque "funcione")

- Que se envíe un mensaje que el usuario no pidió o con un texto distinto al que quería.
- Que usarlo conduciendo requiera mirar o tocar la pantalla.
- Que ponga en riesgo la cuenta de WhatsApp (nada de clientes no oficiales).

## Restricciones

- WhatsApp no ofrece API oficial para chats personales: se usan las notificaciones de Android (lectura y botón de respuesta de la notificación). Si la notificación oculta el texto, Aurora solo sabe que llegó algo.
- Solo Android.
- Se necesita internet para la IA (Claude por API).
- Privacidad: el texto de mensajes y notificaciones que Aurora procese se envía a la API de Claude. Debe poder excluirse apps/chats.

## Enfoques considerados

1. Todo en el celular — simple, pero depende del celular encendido y no sirve de base para domótica.
2. **Hub en casa (elegido)** — equipo siempre encendido con el cerebro; el celular captura/envía; el cuerpo es la interfaz.
3. Cuerpo como cerebro — autónomo pero difícil de construir y mantener.

Elegido: 2, porque recordatorios y domótica necesitan algo siempre encendido y el usuario ya tiene un equipo para eso.

## Arquitectura

- **Hub (casa):** cerebro de Aurora. Conversación con Claude mediante herramientas (tool use): leer notificaciones, enviar respuesta, crear alarma/recordatorio, crear cita, (después) controlar dispositivos. Guarda recordatorios y estado.
- **App Android:** captura notificaciones, ejecuta la respuesta (botón de respuesta de la notificación), alarmas locales y activación por voz en el coche; habla con el hub.
- **Cuerpo físico (cuarto):** bocina + micrófono, y pantalla/luces como combinación; interfaz del hub. Se define el hardware en el plan.
- **Voz:** detección de sonido/palabra de activación en el dispositivo, reconocimiento de voz y síntesis de voz.

## Decisiones tomadas por el usuario

- Responder solo cuando él dicta qué responder.
- WhatsApp como canal principal, más las demás notificaciones.
- Android.
- Cuerpo que combine varias funciones; conversación natural; IA con Claude.
- Uso por voz en el coche y en el cuarto, activada con un sonido.

## Mis decisiones (a revisar)

- Antes de enviar un mensaje, Aurora **lo lee de vuelta y pide confirmación por voz**.
- Conduciendo: solo voz, respuestas cortas; Aurora lee notificaciones en voz alta solo si el usuario lo permite.
- Claude vía API; modelo concreto (rapidez vs. calidad) se decide en el plan.
- v1 del cuerpo sin movimiento.

## Acceso remoto (decisión del usuario: Tailscale)

- El teléfono debe poder usar Aurora con datos móviles mientras el hub está en casa.
- Se usa **Tailscale** (red privada entre dispositivos): hub y teléfono con la misma cuenta; la app apunta a la dirección Tailscale del hub (`http://100.x.x.x:8765` o su nombre MagicDNS). El hub no se expone a internet; no requiere cambios de código.
- Condición: el equipo del hub debe estar encendido y sin suspensión mientras Aurora deba atender alarmas y recordatorios. Aurora no sustituye la alarma normal del teléfono para avisos críticos.
- Pendiente de verificar por el usuario: condiciones y plan gratuito vigentes de Tailscale.
- A largo plazo, mover el hub a un equipo pequeño siempre encendido o a un servidor sin cambiar el código.

## Costos (decisión del usuario: Haiku + voz gratis)

- IA: `claude-haiku-5-5` ≈ $12 MXN/mes en uso normal (50 peticiones al día; $18 MXN/USD, precios de la API a 2026-11-03).
- Voz: sin costo. Teléfono: `SpeechRecognizer` y `TextToSpeech` de Android; cuarto: faster-whisper + Piper locales.
- Respaldo si la calidad en español no alcanza: Google Speech ≈ $19 MXN/mes (uso normal; hasta ~3x si redondea cada petición).
- El teléfono manda solo texto al hub (`POST /utterance`); el hub no recibe audio del teléfono.

## Pendiente para el constructor

- Palabra de activación: **"Aurora"** (decidido por el usuario). Falta elegir el motor de detección.
- Modelo y especificaciones del equipo que será el hub.
- Hardware exacto del cuerpo.
- Comprobar en el teléfono real que el reconocimiento sin conexión entiende bien el español; en el cuarto, medir el tiempo de respuesta de faster-whisper.
- Calendario a usar (Google Calendar u otro).
