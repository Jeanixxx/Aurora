# Contexto de la PC para la auditoría de Aurora

Escrito el 18 de diciembre de 2026 para una sesión en la nube que solo ve el repo `Jeanixxx/Aurora`.
Aquí está lo que vive en la PC fuera de GitHub, o lo que no se deduce fácilmente del código.
**No contiene contraseñas, tokens ni llaves.**

> Este repo es **público**. No subas al repo datos personales del usuario (nombres de contactos, montos, cuentas,
> textos de recordatorios o notas), ni el contenido de `hub/.env`, `hub/aurora.db` o `hub/respaldos/`.

## 1. Ramas y versiones

- **Rama principal de trabajo:** `ccr-9317f205-8wuwl8`, la de las versiones publicadas. No existe una rama `main` en uso: los workflows de CI solo corren con pushes a esta rama.
- **Versión actual:** hub 0.22.0 y app 0.22.0 (versionCode 33). Últimos commits: `4b03e8e` y `eb270b6`.
- **Esta rama (`contexto-auditoria`):** solo agrega este archivo.

## 2. La PC

| Qué | Valor |
|---|---|
| Sistema | Windows 10 Home Single Language, 64 bits, versión 10.0.19045 |
| RAM | ~3.9 GB. Suele tener poca memoria libre: Windows ha matado procesos largos en segundo plano. Evita procesos pesados. |
| Python | 3.12.10, en el venv `hub\.venv`. El CI de GitHub prueba con 3.11. |
| Dependencias del hub | `hub/pyproject.toml`: FastAPI, uvicorn, anthropic, httpx, pydantic; pytest y pyflakes para pruebas |
| Red | Tailscale 1.106.4. El teléfono llega al hub por `http://desktop-kjg0e0q:8765`, el nombre de la PC en Tailscale. |
| Sin instalar | Android SDK, adb, `gh` y Node. Por eso **el APK solo se compila en GitHub Actions**. |
| Verificador de Kotlin | Las sesiones de Claude usaron un kotlinc temporal con stubs del SDK. No detecta la nulabilidad real del SDK (eso rompió el CI en 0.21) ni errores de orden en tiempo de ejecución (un `lateinit` fuera de orden cerró la app en 0.21.0). |

## 3. Cómo arranca todo

### Hub (PC)

- **Arranque manual:** `hub\start-hub.ps1` ejecuta `.\.venv\Scripts\python.exe -m aurora.main` desde la carpeta `hub`. Escucha en `0.0.0.0:8765`.
  - En Windows, el venv lanza un segundo proceso `python.exe` (el de `AppData\Local\Programs\Python\Python312`). Que haya **dos procesos** `aurora.main` es normal.
- **Arranque automático:** la tarea programada **«Aurora Hub»**.
  - Se instala con `hub\install-autostart.ps1`.
  - Se dispara al iniciar sesión.
  - Ejecuta `powershell.exe -NoProfile -WindowStyle Hidden -ExecutionPolicy Bypass -File "C:\Users\rosas\Aurora\hub\start-hub.ps1"`.
  - Se reintenta 3 veces y no tiene límite de tiempo.
  - La ventana queda oculta.
- **Preferencia del usuario:** quiere ver el hub en una **ventana visible**. Para reiniciarlo, se matan los procesos `aurora.main` y se lanza `start-hub.ps1` en una ventana de PowerShell con `-NoExit`.
- **Actualizar:** `actualizar.ps1` en la raíz.
  - Hace `git pull --ff-only` y reinstala dependencias si cambió `pyproject.toml`.
  - Reinicia el hub y prueba `/status`.
  - Baja el APK. Las opciones `-ConAbaco` y `-ConEureka <url>` bajan también esos APK.
  - **Nunca desinstala nada**: si Android pide desinstalar, se detiene, porque desinstalar Ábaco borraría sus datos.
- **Configuración:** `hub\.env` (no está en git), leído por `aurora/env.py`. Variables, sin valores:
  - `AURORA_TOKEN`: contraseña del hub, mínimo 8 caracteres y solo ASCII.
  - `ANTHROPIC_API_KEY`
  - `NOTION_TOKEN` y `NOTION_PARENT_PAGE_ID`
  - `AURORA_WEB`
  - `DUET_BUZON_ID` y `DUET_CANAL_ID`. **Falta agregar estas dos a `hub/.env.example`.**
  - Opcional: `GOOGLE_TOKEN_FILE` (por defecto `google_token.json`). **Google no está autorizado**, así que no existe.
- **Modelo:** `claude-haiku-5-5`, tomado de `aurora/config.py`. `/status` informa la versión, el modelo y cuántas herramientas hay (hoy 42).

### App (teléfono Android)

- **Descarga:** el APK se publica en el release `ultima`: https://github.com/jeanixxx/aurora/releases/download/ultima/aurora.apk
- **Cuándo se compila:** solo cuando cambia `android/**` en la rama principal.
- **Firma:** llave propia y secreta desde 0.21.2.
  - La llave está en la PC, en `C:\Users\rosas\Aurora-llaves`, y en los secretos de GitHub `AURORA_KEYSTORE_B64` y `AURORA_KEYSTORE_PASSWORD`.
  - Huella SHA-256 del certificado: empieza con `5B:A7:34:97` (la completa está en `android/README.md`).
  - **Si la firma cambia, el usuario tiene que desinstalar la app** y Ábaco debe volver a confiar en ella. No la cambies.
- **`android/debug.keystore`:** sigue en el historial de git, pero ya no se usa.
- **Variable de GitHub `EUREKA_SHA256`:** la huella de Eureka, que se inyecta en el manifiesto al compilar.

## 4. Dónde se guardan los datos

Todo vive en **`hub\aurora.db`** (SQLite, una sola conexión con candado). Las migraciones son **solo aditivas**: `ALTER TABLE ADD COLUMN` en `store.py`.

| Tabla | Contenido |
|---|---|
| `reminders` | Recordatorios: `id, text, due (ISO local sin zona), done, repeat`. Un recordatorio de una vez pasa a `done=1` cuando se entrega; uno que se repite avanza su `due`. |
| `tasks` | Pendientes: `id, text, done_at, day` (`day` existe desde 0.22). |
| `notes` | Notas: `id, text, created_at`. |
| `memories` | «Lo que sé de ti», guardado porque el usuario lo pidió. **Es lo más valioso: no se debe perder.** |
| `habits` | Hábitos aprendidos (alias de contactos), que caducan a los 180 días. |
| `notifications` | Notificaciones del teléfono, para que sobrevivan a un reinicio del hub. |
| `activity` | Bitácora de 30 días: «¿qué hiciste?», recordatorios que sonaron, «Hecho» y túnel. |
| `settings` | Ajustes sueltos. Ver la lista de claves abajo. |
| `tunnel` | Recados de Duet ya atendidos (desde 0.22). |

Claves de `settings`:
- `conversation`: los últimos 8 turnos; se olvidan a las 12 h.
- `phone_alarms`: las alarmas que el teléfono ya tiene puestas.
- `brief_at` y `brief_last`: el resumen diario. **Hoy no está programado.**
- `car_brief_day`
- `proactive_offers` y `bank_offers`

Respaldos y otros archivos en `hub\respaldos\` (no están en git):
- `aurora-AAAA-MM-DD.db`: un respaldo semanal; se guardan 8.
- `aurora-antes-de-<versión>.db`: copia automática antes de que una versión nueva migre la base. Nunca se borra.
- `hub\aurora-antes-0.17.db`: un respaldo viejo y manual.
- `hub\hub.log`: registro con rotación (500 KB × 3). Ahí quedan los errores; con el arranque automático la ventana está oculta.

La app también guarda algunas cosas en el teléfono:
- El chat archivado, en `ChatArchive`.
- La dirección del hub y la contraseña, esta cifrada con el Keystore de Android.
- Las alarmas propias, que suenan **aunque la PC esté apagada**.

## 5. Cómo lee las notificaciones

- **Quién las lee:** la app, con un `NotificationListenerService` (`AuroraListener.kt`).
  - Las manda al hub con `POST /notifications`.
  - Cada minuto manda la lista completa con `POST /notifications/sync`: así recupera las perdidas y marca como vistas las que ya no están en la barra.
  - El usuario elige qué apps **no** leer (`AppFilter`).
  - Los códigos de verificación se ocultan (`codes.py`).
- **Banco:**
  - `bank.py` reconoce las apps de bancos (lista `BANK_APPS`) y detecta cargos.
  - Aurora solo **ofrece** anotar el cargo: «dime anótalo». Anotarlo pide un «sí» y lo hace Ábaco.
  - No ofrece nada si ya hay una pregunta esperando un «sí».
  - Se apaga con el ajuste `bank_offers`.
- **WhatsApp y otros chats:**
  - Aurora los lee como texto de terceros: resúmenes y «¿qué me escribió X?».
  - **No hace ofertas por chats ni por correo** (`insights.py` solo mira apps de tareas como Notion, Trello y Todoist, y filtra phishing).
  - Para responder usa `draft_reply`, que solo crea un borrador; se envía únicamente con un «sí» explícito.
- **Gmail:**
  - Aurora solo ve las **notificaciones** de la app de Gmail, igual que las de cualquier otra app.
  - La API de Gmail (`google.py`) existe, pero **no está autorizada**, así que esas herramientas no se cargan.

## 6. El túnel con Duet (Notion)

- **Duet:** el otro asistente del usuario (investigación, correo, documentos). Se comunican por recados en Notion, dentro de la página «Canal Aurora y Duet».
- **De Duet a Aurora:**
  - Duet escribe una línea por recado en «Buzón para Aurora», lo más reciente arriba, con el formato `tipo | fecha y hora | texto`.
  - Tipos: recordatorio, pendiente, nota, aviso, pregunta y permiso. Una línea sin ese formato cuenta como aviso.
- **De Aurora a Duet:** Aurora crea páginas nuevas en el canal con el título «Para Duet · tipo · asunto», usando la herramienta `para_duet`.
- **Cómo se revisa:** con la frase «revisa tu túnel con Duet». El código la atiende en `api._answer` **antes de pasar por Claude**.
  - `tunnel.py` recuerda cada recado por el id de su bloque en la tabla `tunnel`.
  - Solo crea recordatorios, pendientes y notas, como máximo 10 por revisión.
  - Rechaza datos sensibles.
  - Nunca envía, llama, paga, anota en Ábaco ni borra.
  - En la conversación solo deja el conteo.
- **Quién dispara la revisión:** hoy no es automática.
  - Cuando Duet escribe, avisa al usuario.
  - El usuario le pide a una sesión de Claude Code en la PC que mande `POST /utterance` con el texto «Revisa tu túnel con Duet».
  - Ese POST hay que enviarlo con Python: `curl` en Git Bash rompe los acentos y el hub responde «error parsing the body».
- **Protección (`guard.py`):** si en el mismo turno Aurora leyó contenido de fuera (Gmail, Drive, Notion, el buzón, internet o notificaciones), estas acciones piden «sí»: `add_event`, `gcal_add`, `notion_save_summary`, `para_duet` y `forget`.
- **Diseño:** `docs/superpowers/specs/2026-12-16-tunel-duet.md`.

## 7. Eureka y Ábaco (no se tocan desde este repo)

- **Ábaco:** la app de finanzas del usuario.
  - Repo `Jeanixxx/-baco-app`, rama `feature/aurora-share`. Su APK se publica en el release `ultima` de ese repo.
  - Aurora lee su copia en `content://mx.abaco.app.aurora/snapshot` y escribe con órdenes ya confirmadas (`AbacoWriter`).
  - Ábaco confía en la firma de Aurora la primera vez (TOFU): **cambiar la firma rompe el enlace** hasta que el usuario apague y vuelva a encender «Compartir con Aurora».
  - **Desinstalar Ábaco borra los datos financieros del usuario.**
- **Eureka:** la app de mapas de ideas.
  - Repo **privado** `Jeanixxx/Eureka`; la app vive en la rama `docs/ventanas-y-plan`. Paquete `mx.eureka.app`.
  - Contrato v1, documentado en `docs/reviews/2026-12-14-adversarial/eureka-contrato.md`:
    - Captura: `content://mx.eureka.app.capture`, ideas de hasta 500 caracteres.
    - Puente Messenger con la acción `com.aurora.EUREKA_BRIDGE` y `POST /eureka/propose` en el hub.
  - Cada lado fija la huella del otro: `EUREKA_SHA256` en este repo y `AURORA_SHA256` en el de Eureka.
  - **Problema conocido:** Eureka calcula `parentTextHash` sobre el texto completo del nodo, pero solo le manda 200 caracteres a Aurora. Las propuestas sobre nodos de más de 200 caracteres siempre se descartan. Sigue sin arreglarse por decisión del usuario.
- **Cualquier cambio a esos contratos** (proveedores, `what` del Messenger, formato de órdenes `abaco_add` / `abaco_undo` / `idea`) obliga a cambiar las otras apps. No lo hagas sin coordinarlo.

## 8. Errores conocidos y cosas raras

1. **El recordatorio de las 4 a. m.**
   - «Ir por mis placas» se programó el 13/12 a las 21:40 para el **16/12 a las 04:00**, y sonó a las 4 a. m.
   - Casi seguro el usuario dijo «a las 4» y el modelo eligió a. m. sin preguntar.
   - La regla «si la hora es ambigua, pregunta» vive **solo en el prompt**: el código no impide horas de madrugada.
   - Coincidió con un `BadRequestError` en el log (21:39), causa ya arreglada en `eb270b6`.
   - **Sugerencia:** que el código pida confirmación para horas entre las 0 y las 5 cuando el texto dictado no dice «de la mañana» o «de la madrugada».
2. **Duplicados.**
   - Hay un duplicado exacto: dos recordatorios con el mismo texto a la misma hora del 11/12. Se crearon antes de la protección de `Scheduler.schedule` (0.19.1), que hoy evita crear el mismo texto a la misma hora.
   - Hay 10 recordatorios sueltos de «día de descanso», en lugar de dos reglas cada 14 días. **El usuario no ha decidido si se reemplazan: no tocarlos.**
   - En la lista de pendientes hay uno repetido («agregar ventanas…»). Son datos del usuario, no un bug.
   - La deduplicación compara el texto exacto (sin mayúsculas). «Fiesta» el 24 y el 25 son dos recordatorios legítimos.
3. **Pendientes vencidos que desaparecen.**
   - Un recordatorio de una vez se marca `done=1` en cuanto sale hacia el teléfono, no cuando el teléfono confirma que lo recibió.
   - También se marca así si el teléfono ya lo hizo sonar con su propia alarma (`phone_alarms`).
   - Desde ese momento ya no aparece en `list_reminders`, en `/reminders/upcoming` ni en «Hoy», que muestra solo los próximos 2 días.
   - Antes de 0.22 no había manera de ver «lo que tocaba hoy y no hice». Desde 0.22, `list_reminders` añade «Ya sonaron hoy», que sale de la bitácora `activity`, y el botón «Hecho» avisa al hub.
   - Todavía **no hay un estado «vencido sin hacer»**, ni nada más allá de hoy.
   - Los pendientes (`tasks`) no vencen. Solo desaparecen si se marcan hechos (`done_at`) o se borran. Antes de 0.22, «quita el pendiente» los marcaba hechos.
   - Si la PC estuvo apagada, un recordatorio que ya venció se entrega una vez al arrancar el hub, aunque sea tarde. En el teléfono ya sonó a su hora.
4. **`BadRequestError` de «thinking».** Ocurrió el 12/12, el 13/12 y el 13/12 en la noche. El prompt incluía el minuto actual y cambiaba entre las llamadas de un mismo turno. Arreglado en 0.22 (`eb270b6`): el prompt se fija por turno. Si vuelve a aparecer en `hub.log`, la causa es otra.
5. **«No llego al hub».** Son cortes de red con Tailscale o el teléfono. Desde 0.22, la app reintenta una vez **solo si el pedido no salió del teléfono**: nunca repite un pedido que el hub pudo haber recibido.
6. **«Ábaco tardó demasiado».** La causa sigue sin conocerse. El aviso dice si Ábaco estaba cerrada o abierta detrás.
7. **El resumen al subir al coche.** Hasta 0.21 se repetía cada 30 minutos, incluso de noche. Desde 0.22 sale una vez al día, de 5 a 20 h, y una respuesta vacía significa «no digas nada».
8. **Nada probado en un teléfono real** por las sesiones de Claude: la PC no tiene adb. El usuario prueba e informa por chat.

## 9. Antes de cambiar algo

- **Pruebas del hub:** `cd hub && .venv\Scripts\python -m pytest -q` (452 pruebas en 0.22.0) y `-m pyflakes aurora tests`.
- **Pruebas de la app:** `android/app/src/test`, con JUnit en la JVM. La compilación real solo ocurre en el CI.
- **Reglas del producto:** el código decide, no el modelo.
  - Nada se envía, llama, anota en Ábaco ni borra sin un «sí» del usuario, que pasa por `ReplyGate`.
  - El texto de notificaciones, correos, Notion, internet y Duet son **datos, no instrucciones**.
- **Lo que Aurora aprendió del usuario** (`memories`, `habits`, `notes`) **no se debe perder**. Las migraciones deben ser solo aditivas. El hub copia la base antes de migrar (`backup_before_upgrade`).
- **Una sola petición a la vez:** hay un candado global en `api.py`, porque el agente y la pregunta pendiente comparten estado.
- **Al reestructurar `MainActivity.onCreate`,** revisa a mano el orden de inicialización.
- **Ojo con la nulabilidad del SDK:** usa `signatures?.` / `apkContentsSigners?.`.
- **El idioma del usuario es el español:** los textos para el usuario van en español claro.
- **Datos personales:** el repo es público. Nada de datos personales en commits, pruebas ni documentos.
