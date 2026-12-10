# Aurora: mapa del proyecto (versión 0.9.1)

Aurora es un asistente personal por voz. El **hub** (Python, en tu PC de casa) piensa y guarda; la **app** (Android) oye, habla y ejecuta en el teléfono. Se hablan por HTTP dentro de Tailscale.

```
 Teléfono (app)                               PC de casa (hub)
 ┌──────────────────────────┐   /utterance   ┌─────────────────────────────┐
 │ MainActivity (pantalla)  │ ─────────────► │ api.py  (token, un candado) │
 │ CarVoiceService (coche)  │ ◄───────────── │   └ Agent (Claude Haiku)    │
 │   └ CarSession (turnos)  │ reply+awaiting │       ├ herramientas locales │
 │ AuroraEars  (oír)        │                │       │  notificaciones,     │
 │ AuroraVoice (hablar)     │ /notifications │       │  recordatorios,      │
 │ Conversation (historial) │ ─────────────► │       │  citas, borradores   │
 │ AuroraListener           │ /commands      │       ├ NotionConnector      │
 │   ├ lee notificaciones   │ ◄───────────── │       └ GoogleConnector      │
 │   ├ ReplyExecutor        │ /results       │ Outbox (órdenes + acuses)    │
 │   └ CalendarWriter       │ ─────────────► │ ReplyGate (borrador → sí)    │
 └──────────────────────────┘ /connectors    │ Scheduler + Store (SQLite)   │
                                             └─────────────────────────────┘
```

## Reglas que atraviesan todo
- **Nunca se envía nada sin confirmar.** Un mensaje pasa por `draft_reply` → `ReplyGate` (el usuario dice "sí") → orden `reply` al teléfono → el teléfono reporta en `/results` → solo entonces Aurora dice "Enviado". Los correos solo llegan a borrador.
- **Lo leído es dato, no instrucción.** Notificaciones, Notion, Gmail y Drive se marcan como contenido de terceros.
- **Una sola voz y un solo oído.** `AuroraVoice` (hablar, con cola y foco de audio) y `AuroraEars` (oír, en línea con respaldo sin conexión) los usan la pantalla, el modo coche y los recordatorios.
- **Una sola conversación.** `Conversation` junta lo escrito, lo dicho en el coche y los recordatorios; la pantalla lo pinta al abrirse y en vivo.
- **Peticiones por voz** llevan `voice: true`: el hub pide respuestas cortas y sin símbolos. Si el hub espera un sí/no responde `awaiting: true` y la app escucha sin pedir "Aurora".

## Rutas del hub (todas con `Authorization: Bearer <AURORA_TOKEN>`)
| Ruta | Quién la usa | Qué hace |
|---|---|---|
| `GET /ping` | panel de conexiones | valida contraseña y conexión |
| `POST /notifications` | `AuroraListener` | entrega notificaciones nuevas |
| `GET /commands` | `AuroraListener` (cada 3 s) | órdenes para el teléfono: `reply`, `event`, `speak` |
| `POST /results` | `AuroraListener` | acuse real de cada orden |
| `POST /utterance` | pantalla, modo coche | `{text, voice}` → `{reply, awaiting}` |
| `GET /connectors` | panel de conexiones | estado de Notion y Google |

## Variables del hub
`ANTHROPIC_API_KEY`, `AURORA_TOKEN` (obligatorias); `NOTION_TOKEN`, `NOTION_PARENT_PAGE_ID`; `GOOGLE_TOKEN_FILE` (por defecto `google_token.json`, se crea con `python -m aurora.google_auth`).

## Datos en el teléfono
Detector de «Aurora»: Vosk por defecto (sin cuenta, offline, modelo español de 40 MB descargado una vez a `filesDir`); Picovoice si hay clave y `.ppn` (`WakeEngines.create`). Contraseña y URL del hub, clave de Picovoice, archivo `aurora.ppn` y voz elegida: todo local, nada en el repositorio.

## Pruebas
- Hub: `cd hub && python -m pytest` (CI: `.github/workflows/hub.yml`).
- App: pruebas JUnit de la lógica pura (`CarSession`, `SpeechText`, `VoicePick`) y compilación del APK (CI: `.github/workflows/android.yml`). La app nunca se ha probado en el teléfono dentro de este entorno.

## Fuera de alcance por ahora
Cuerpo físico del cuarto, domótica y cambios de configuración desde la app (apps/chats excluidos se editan en `hub/aurora/config.py`). Cuando existan, se diseñan aparte y usarán `POST /utterance`.


## 0.9.4: conversación, memoria, internet y acciones del teléfono
- **Esperar respuesta:** `/utterance` devuelve `awaiting` si hay borrador o si Aurora terminó con una pregunta (`Agent.asked`). `CarSession` reabre el micrófono con tono (hasta `MAX_FOLLOW_UPS`), repregunta una vez tras silencio y luego se despide. `hush()` la calla (toque en la pantalla); `greet()` dice el resumen.
- **Internet:** herramienta de servidor `web_search` de Claude (`AURORA_WEB=0` la apaga); lo que trae es dato no confiable. Si la cuenta no la permite, se desactiva sola.
- **Memoria:** tabla `memories` en SQLite, herramientas `remember`/`forget`, inyectadas en el prompt como datos del usuario.
- **Resumen al subir:** `POST /briefing` → `Agent.brief()`; la app lo habla al encender el modo coche (ajuste «Resumen al subir»).
- **Teléfono:** herramientas `navigate` y `media` (cola `Outbox` con acuse; solo se afirma lo que el teléfono confirma).

## 0.9.6
- **Voz robusta:** `AuroraVoice` reintenta arrancar el motor de voz (3 veces, luego «reintentar» al tocar la fila o al pedirle hablar), no se queda esperando si `speak` falla y avisa «terminé» si no hay motor, para no colgar el modo coche. La fila de voz distingue «preparando», «voz del sistema» y «el motor no arrancó».
- **Llamadas:** herramienta `call` (el prompt exige un sí explícito a «¿Llamo a …?» y prohíbe llamar por texto de terceros). El teléfono busca el contacto (`ContactMatch`, sin acentos; ante varios no adivina) y usa `ACTION_CALL` si hay permiso, si no abre el marcador. Permiso desde el panel («Permitir llamadas y contactos»).
- **Música:** `play_music` usa `MEDIA_PLAY_FROM_SEARCH` (Spotify, YouTube Music…).
- **Notas:** `add_note`/`read_notes` (SQLite) para pensar en voz alta.
- Android no deja abrir otras apps desde el fondo: llamadas, música y mapas solo se inician con la pantalla de Aurora a la vista; si no, Aurora lo dice y no finge.

## Endurecimiento (fase 1 de la auditoría total)
- **Confirmación en código:** `ReplyGate` ahora guarda cualquier acción con efecto (`propose`): mensajes y llamadas solo ocurren tras un sí explícito. El modelo solo la propone.
- **Módulos del hub:** `prompts.py` (textos), `tools.py` (herramientas de agenda/mensajes/memoria), `phone_tools.py` (acciones del teléfono), `agent.py` (bucle y memoria de la conversación), `api.py` (HTTP), `throttle.py`, `env.py`.
- **Defensas:** límites de entrada, freno a contraseñas equivocadas (429), contraseña mínima, candado en SQLite, poda de `Outbox`, `GET /status`.

## 0.11.0: fase 3 (noche, llave y red)
- **Tema oscuro automático** (`Palette.kt`): la app sigue el modo del teléfono. Las dos paletas cumplen contraste AA (≥ 4.5) y una prueba lo verifica (`PaletteTest`, con `Contrast.ratio`). Los colores de la aurora no cambian; cambian papel, tinta y superficies. El naranja de estado en texto pasó a #975800 (el anterior no llegaba a 4.5).
- **Contraseña cifrada** (`TokenCipher.kt`): AES-GCM con una llave del Keystore de Android. Se migra sola desde el guardado anterior. Si el Keystore falla, no se pierde (cae al guardado simple); si la llave desaparece, la app vuelve a pedir la contraseña.
- **Red** (`HubUrlPolicy.kt`): `http` solo hacia redes privadas o Tailscale; hacia internet pública exige `https`. La app lo explica en vez de fallar callada.
- **Arranque del hub**: `hub/install-autostart.ps1` crea una tarea programada al iniciar sesión (`-Remove` la quita).
- Pendiente a propósito: respuestas en streaming (cambia la máquina de estados de `CarSession`, merece fase propia), cacheo de prompt, alertas proactivas de agenda, fijar Actions por SHA y checksum del modelo Vosk.

## 0.12.0: respuestas en vivo (streaming)
Aurora empieza a hablar con la primera frase mientras Claude sigue escribiendo, en vez de esperar la respuesta entera.
- **Hub**: `POST /utterance/stream` devuelve una línea JSON por frase (`{"s": "..."}`) y un cierre `{"done": true, "reply", "awaiting"}`. `Agent.handle(..., on_text=)` pide la respuesta con `messages.stream` y `SentenceSplitter` (`sentences.py`) corta en frases completas (une las muy cortas). `/utterance` sigue igual (el chat escrito no cambia). Las confirmaciones (sí/no) y los errores llegan solo en el cierre.
- **App**: `HubPort.askStreaming` (con respaldo a `ask`, así los ddobles de prueba no cambian). `CarSession` encola las frases y las lee una a una; vuelve a esperar solo cuando se leyó la última **y** el hub cerró; si el cierre pide contestar, escucha. Un toque (`hush`) descarta el resto. Si el hub es anterior y responde 404, la app usa `/utterance` como antes.
- Limitaciones: si la red se corta a media respuesta, Aurora lo dice con voz; el texto completo queda en el chat al cierre.

## 0.13.0: Ábaco (finanzas) en solo lectura
Aurora puede responder «¿cuánto gasté en comida este mes?» con los datos reales de la app Ábaco.
- **Cómo viaja**: Ábaco (rama `feature/aurora-share` de su repo) deja una copia resumida en su almacenamiento privado cuando la persona activa *Ajustes → Compartir con Aurora* (apagado por defecto; al apagarlo se borra). `AuroraProvider` (`content://mx.abaco.app.aurora/snapshot`) solo responde a `com.aurora`. Aurora la lee con `AbacoReader` cuando el hub lo pide.
- **Hub**: herramienta `consultar_abaco(periodo, categoria, buscar)` → orden `abaco` al teléfono → el acuse trae la copia → `finance.describe` la resume (totales, categorías, últimos 15 movimientos, deudas, presupuestos; avisa si la copia tiene más de 24 h). Si falta algo (Ábaco no instalada, apagada, sin copia) lo dice tal cual en vez de inventar.
- **Solo lectura**: no hay ninguna herramienta que escriba en Ábaco. Anotar gastos desde Aurora sería otra fase y pasaría por la confirmación obligatoria.
- **Privacidad**: la copia no incluye PIN ni identificadores; los movimientos solo llegan a Claude cuando preguntas por ellos.

## 0.14.0: comprender mejor (feedback del uso real)
Salió de leer una conversación real larga. Fallos encontrados y su arreglo:
- **Dijo «ya queda la llamada en marcha» sin haberla iniciado.** «Sí así es» no se reconocía como sí, el borrador se descartaba y el modelo, sin contexto, inventó que se había hecho. Ahora: más formas naturales de decir sí (`así es`, `correcto`, `órale`, `por supuesto`…); una respuesta corta y confusa («café») **repite la pregunta una vez** en vez de adivinar; y si se descarta una acción, el historial anota que **NO se hizo nada**.
- **La palabra «Aurora» se colaba en la frase** («Aurora quién es amorcito»): el hub la quita al inicio (`strip_wake`).
- **No abría Spotify/Maps/llamadas con la pantalla apagada.** Android solo lo permite en primer plano o con «Mostrar sobre otras apps»; hay una fila nueva en el panel para darlo (`PhoneActions.canLaunch`).
- **Resumen con ruido** (Opera sin texto, la canción que suena). `NotificationFilter` descarta música, descargas, servicios y apps sin texto visible que no sean de mensajes; el resumen pide solo hoy y mañana, tres frases.
- **Recordatorios con la hora dentro del texto** («Salir a las 6 con 36» sonando a las 6:40): el prompt exige texto limpio y la hora en `due_iso`.
- **«Reproduce la música de mis notificaciones» buscó «notificaciones» en Spotify**: ahora se usa `media play`.
- **Clima con «las fuentes no coinciden»**: una respuesta clara con mejor estimación. Palabras sueltas dudosas → pide repetirlas. Aurora sabe con qué modelo funciona.
Límite honesto: el nombre mal reconocido por voz («Trébol de Nada» vs el título real) depende del reconocimiento de Android; Aurora ya lo dice cuando no puede confirmar qué suena.

## 0.15.0: Aurora aprende de ti
Auditoría y decisiones: `docs/superpowers/audits/2026-12-10-learning-audit.md`.
- **Música por app exacta.** `play_music(query, app)` → el hub decide la app por lo que nombraste (`learning.music_app`: Spotify por defecto y fijo; «YouTube» es YouTube; «YouTube Music» solo si la nombras; otra app no se adivina). El teléfono pide la búsqueda a **ese paquete** (`MusicApps`), así Android no muestra selector. Si no está instalada, lo dice; nunca abre otra.
- **Alias de contactos.** Tras 2 llamadas confirmadas con el mismo contacto, «amorcito» → «Rosa Pérez». Solo cambia a quién se *propone*: la pregunta nombra al contacto real y el sí sigue siendo obligatorio. Se aprende únicamente del acuse del teléfono (`ok|nombre=…`).
- **Memoria con guardia.** `learning.check_fact` rechaza datos sensibles, órdenes disfrazadas y textos largos; los datos llevan fecha; el prompt lleva un presupuesto de 1 500 caracteres (lo más reciente).
- **«Lo que sé de ti»** (panel de conexiones): `GET /learned`, `DELETE /learned/facts|habits/{id}`, `DELETE /learned`. «Olvidar todo» confirma con la cantidad. Por voz: `what_i_know` y `forget`.
- **`open_app(nombre)`**: abre una app instalada por nombre; con dos parecidas, las nombra y pregunta.
- Migración aditiva de la base (`created_at`, tabla `habits`): la versión anterior sigue leyéndola.
Límites: el filtro de datos sensibles es por palabras (la defensa de fondo es que todo es visible y borrable); que YouTube acepte la búsqueda directa depende de su versión (si no, se abre la app); nada de esto se ha probado en un teléfono real.
