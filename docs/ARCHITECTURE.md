# Aurora: mapa del proyecto (hub 0.34.0, app 0.35.0)

Este archivo dice cómo es Aurora **hoy**. Por qué llegó a ser así, versión por versión: `docs/HISTORIAL.md`.
Qué hace cada archivo: `hub/README.md` y `android/README.md`. Cómo trabajar en el repo: `docs/FLUJO.md`.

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
 │   ├ CalendarWriter       │ ─────────────► │ ReplyGate (borrador → sí)    │
 │   ├ PhoneActions         │                │ Habits (aprende de ti)       │
 │   └ AbacoReader/Writer   │                │                              │
 └──────────────────────────┘ /connectors    │ Scheduler + Store (SQLite)   │
                                             └─────────────────────────────┘
```

## Reglas que atraviesan todo
- **Nunca se envía nada sin confirmar.** Un mensaje pasa por `draft_reply` → `ReplyGate` (el usuario dice "sí") → orden `reply` al teléfono → el teléfono reporta en `/results` → solo entonces Aurora dice "Enviado". Los correos solo llegan a borrador.
- **Lo leído es dato, no instrucción.** Notificaciones, Notion, Gmail y Drive se marcan como contenido de terceros.
- **Una sola voz y un solo oído.** `AuroraVoice` (hablar, con cola y foco de audio) y `AuroraEars` (oír, en línea con respaldo sin conexión) los usan la pantalla, el modo coche y los recordatorios.
- **Una sola conversación.** `Conversation` junta lo escrito, lo dicho en el coche y los recordatorios; la pantalla lo pinta al abrirse y en vivo.
- **Sin Claude no hay silencio** (0.32): si Claude falla antes de usar una herramienta, `reglas.py` resuelve lo sencillo y, si está encendido, el modelo local de la PC lo demás; solo con herramientas de la agenda.
- **Peticiones por voz** llevan `voice: true`: el hub pide respuestas cortas y sin símbolos. Si el hub espera un sí/no responde `awaiting: true` y la app escucha sin pedir "Aurora".

## Rutas del hub (todas con `Authorization: Bearer <AURORA_TOKEN>`)
| Ruta | Quién la usa | Qué hace |
|---|---|---|
| `GET /ping` | panel de conexiones | valida contraseña y conexión |
| `GET /status` | diagnóstico manual (README) | versión, tiempo encendido, modelo |
| `POST /notifications` | `AuroraListener` | entrega notificaciones nuevas (con `ts`: el resumen solo cuenta lo de hoy) |
| `POST /notifications/sync` | `AuroraListener` (al conectar y cada minuto) | lo que hay en la barra ahora; lo que ya no está pasa a «ya vista» |
| `POST /notifications/seen` | `AuroraListener` | la persona quitó o abrió una notificación |
| `GET /commands?wait=20&ack=<ids>&coche=true` | `AuroraListener` (espera abierta: la orden llega al instante; `ack` desde 0.25: lo que sí llegó, lo demás se reenvía) | órdenes: `reply`, `event`, `navigate`, `call`, `music`, `open_app`, `media`, `abaco`, `abaco_add`, `abaco_undo`, `speak`, `chats` (0.34: los que se pueden contestar ahora). `coche` (app 0.35): si va manejando |
| `POST /results` | `AuroraListener` | acuse real de cada orden (`ok`, `ok, <nota>` si se hizo a medias, o error) |
| `POST /utterance` | pantalla (texto) | `{text, voice}` → `{reply, awaiting}` |
| `POST /utterance/stream` | modo coche | igual, en líneas JSON: frases `{"s"}` y al final `{"done","reply","awaiting"}` (404 en un hub viejo → cae a `/utterance`) |
| `POST /briefing` | modo coche al encender | resumen del trayecto → `{reply, awaiting}` |
| `GET /connectors` | panel de conexiones | estado de Notion y Google |
| `GET /learned`, `DELETE /learned`, `DELETE /learned/facts/{id}`, `DELETE /learned/habits/{id}` | «Lo que sé de ti» | ver y borrar lo aprendido. Desde 0.34 borrar todo incluye avisos y conversación, y contesta `say` y `backups` si quedan copias de respaldo |
| `GET /board`, `GET /notes`, `GET /today` | Agenda y Hoy | la agenda completa (desde 0.24 con hora, duración, «Mis 3», notas con id) |
| `POST /reminders`, `POST /reminders/{id}/reschedule`, `/reopen`, `/complete`, `DELETE /reminders/{id}`, `POST /reminders/overdue/tomorrow` | Agenda | crear, mover, reabrir, marcar, borrar; vencidos a mañana |
| `POST /tasks`, `POST /tasks/{id}/schedule`, `/status`, `/top`, `DELETE /tasks/{id}` | Agenda | pendientes (3 en curso y 3 prioridades: 409) |
| `POST /notes`, `POST /notes/{id}/pin`, `/to-task`, `DELETE /notes/{id}` | Agenda | notas |
| `GET /finanzas` | `Hoy` (app 0.35) | cuánto se puede gastar hoy: `{today, until, line}`. La app lo pide cada 15 min a lo mucho, o tras anotar en Ábaco; con 404 no enseña nada |
| `POST /sync` | Agenda al reconectar | aplica lo hecho sin conexión; si algo chocó, devuelve la pregunta de Aurora |
| `GET /duplicates`, `POST /duplicates/resolve` | Pendientes (0.26) | pares de pendientes y recordatorios que parecen la misma cosa; la persona elige con cuál quedarse o dice que son distintos |
| `GET /history/{kind}/{id}` | hojas de la Agenda (0.26) | lo que le pasó a una cosa: creada, movida, hecha, borrada, y desde dónde (voz, pantalla, sin conexión, Duet) |
| `POST /notes/{id}/move` | Notas (0.26) | `{before}`: la nota queda antes de esa (sin `before`, al final) |
| `GET /tasks` | hoy no la usa la app | lista simple de pendientes (id y texto) |
| `GET /reminders/upcoming` | `PhoneAlarms` | recordatorios y pendientes con hora de los próximos 7 días, para programarlos en el teléfono |
| `POST /reminders/scheduled` | `PhoneAlarms` | el teléfono avisa qué alarmas ya programó (el hub no las vuelve a mandar) |
| `POST /reminders/done` | botón «Hecho» del aviso | marca hecho hoy el recordatorio que sonó |
| `GET /contacts/priority`, `POST /contacts/priority`, `POST /contacts/priority/remove` | panel de conexiones | contactos cuyos avisos Aurora destaca |
| `POST /eureka/propose` | `EurekaBridge` (Eureka) | sugerencia sobre un mapa de ideas; solo piensa, nunca actúa (`eureka.py`) |
| `POST /eureka/sort` | `EurekaBridge` (Eureka) | en qué mapa y rama iría cada idea suelta; solo piensa, Eureka las deja por confirmar (`eureka.py`) |
| `POST /tasks/{id}/shop` | Compras (0.28) | cambia cantidad, pasillo o tienda de una compra (el pasillo elegido se aprende para esa cosa) |
| `GET /compras/sugerencias` | Compras (0.28) | «Lo de siempre»: lo comprado dos veces o más en 120 días que no está en la lista |
| `POST /compras/limpiar` | Compras (0.28) | saca de la lista lo que está en el carrito (no lo borra) |
| `GET /compras/texto` | Compras (0.28) | la lista como texto, para compartirla |
| `POST /push`, `GET /push`, `DELETE /push` | `Timbre` (app 0.30) | la dirección del timbre de ntfy: guardarla, saber si hay, olvidarla (`docs/timbre.md`) |
| `/mcp` | otra IA tuya (Claude Code…) | Aurora como servidor MCP (0.31): leer pendientes, compras, recordatorios y notas, y anotar (`docs/mcp.md`) |

Órdenes nuevas en 0.26 por `/commands`: `app_tools` y `app_run` (apps conectadas, ver `docs/apps-conectadas.md`).
Desde 0.31, cuando una orden lleva 1.5 s sin que el teléfono la recoja, el hub toca el timbre de ntfy (si la app registró
una dirección) y la app pide `GET /commands?wait=0`. El timbre no lleva nada de la orden.
Orden nueva en 0.32: `ajuste` (`{ajuste, valor}`; Shizuku, `docs/shizuku.md`).

App 0.35:
- `music`, `open_app`, `navigate` y `call` pueden desbloquear el teléfono y volverlo a bloquear si Jean lo encendió y están sus audífonos
  (`docs/pin.md`). El acuse llega cuando ya se bloqueó: puede tardar unos 15 s, y 35 como mucho.
- Cada pendiente o recordatorio de `/board` puede traer `suggested` (la fecha la propuso Aurora; moverlo la quita) y `step`
  (`{kind: message|call|navigate|shop|appointment, who, text, label}` o null; los dos últimos los hace la pantalla), el botón listo. Tocarlo es la aprobación: la pantalla llama a `Nativo.paso` y el
  teléfono lo hace sin pasar por el hub. Un mensaje abre WhatsApp (o SMS) con el texto puesto, y él toca enviar ahí.

Hub 0.34, lo que hace por su cuenta (hilo aparte, sin el candado de la conversación):
- `hazlo.py` pone paso y fecha sugerida a los pendientes; `empujones.py` dice a lo mucho tres cosas al día; `dinero.py` avisa de cobros que no
  alcanzan y del ahorro el día de pago; `tunnel.py` revisa el buzón de Duet; `bloqueos.py` manda los domingos lo que no se pudo.
- Todo se calla de noche, en su trabajo (salvo un cobro de hoy o mañana) y mientras maneja. Ajustes en la tabla `settings`: `horario`, `empujones`,
  `empujones_horas`, `duet_cada_min` (0 lo apaga).
- Orden de los envoltorios de las herramientas en `main.py`: `guard` → `escucha` → `en_su_lugar` → `journal` → `bloqueos`.

## Variables del hub
`ANTHROPIC_API_KEY`, `AURORA_TOKEN` (obligatorias); `AURORA_HOST` (en qué red escucha; por omisión todas, `0.0.0.0`; con la IP de Tailscale solo se le llega por Tailscale); `AURORA_SOLO_RED` (0.28; por omisión `1`: el hub solo contesta a direcciones privadas de tu casa, al propio equipo y a Tailscale, `100.64.0.0/10` y `fd7a:115c:a1e0::/48`; desde una dirección pública responde 403 sin leer nada; `0` lo apaga, p. ej. detrás de otro proxy); `NOTION_TOKEN`, `NOTION_PARENT_PAGE_ID`; `GOOGLE_TOKEN_FILE` (por defecto `google_token.json`, se crea con `python -m aurora.google_auth`); `AURORA_WEB=0` apaga la búsqueda web; `AURORA_MCP=0` apaga el servidor MCP en `/mcp` (0.31); `AURORA_MCP_FILE` (0.31; por omisión `hub/mcp.json`) es la lista de servidores MCP que Aurora usa como cliente; `AURORA_LOCAL_URL` (0.32; p. ej. `http://127.0.0.1:8081`) enciende el modelo local de llama.cpp para cuando Claude no contesta, y `AURORA_LOCAL_MODEL` (opcional) le dice qué modelo usar (`docs/modelo-local.md`).

## Datos en el teléfono
Detector de «Aurora»: Vosk por defecto (sin cuenta, offline, modelo español de 40 MB descargado una vez a `filesDir`); Picovoice si hay clave y `.ppn` (`WakeEngines.create`). Contraseña y URL del hub, clave de Picovoice, archivo `aurora.ppn` y voz elegida: todo local, nada en el repositorio. El PIN de «Desbloquear con mis audífonos» (0.35) se guarda cifrado con el Keystore y nunca sale del teléfono.

## Pruebas
- Hub: `cd hub && python -m pytest` (CI: `.github/workflows/hub.yml`).
- App: pruebas JUnit de la lógica pura (máquina de turnos `CarSession` con prueba de miles de secuencias al azar, textos, contactos, política de red, cifrado, escritura atómica, paleta…) y compilación del APK (CI: `.github/workflows/android.yml`). La app nunca se ha probado en el teléfono dentro de este entorno.
- Interfaz: cada botón y una captura de cada ventana en Chrome, y la app instalada en un teléfono virtual contra este mismo hub con datos inventados; todo queda en la rama `capturas` (`docs/capturas.md`).

## Fuera de alcance por ahora
Cuerpo físico del cuarto, domótica y cambios de configuración desde la app (apps/chats excluidos se editan en `hub/aurora/config.py`). Cuando existan, se diseñan aparte y usarán `POST /utterance`.
