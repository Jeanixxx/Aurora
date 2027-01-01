# Aurora: historial de versiones

Qué cambió en cada versión y por qué, de la más vieja (arriba) a la más nueva (abajo). Antes vivía al final de
`docs/ARCHITECTURE.md`; se pasó aquí tal cual (22 dic 2026) para que el mapa quede solo con lo que es verdad hoy.

Cómo leerlo: una sección puede describir algo que una versión posterior reemplazó (por ejemplo, la música de 0.9.6 la
cambió 0.15). Para saber cómo funciona algo **hoy**, manda `docs/ARCHITECTURE.md` y el código; este archivo sirve para
entender por qué se decidió así. Cada versión nueva agrega su sección al final.

## 0.9.4: conversación, memoria, internet y acciones del teléfono
- **Esperar respuesta:** `/utterance` devuelve `awaiting` si hay borrador o si Aurora terminó con una pregunta (`Agent.asked`). `CarSession` reabre el micrófono con tono (hasta `MAX_FOLLOW_UPS`), repregunta una vez tras silencio y luego se despide. `hush()` la calla (toque en la pantalla); `greet()` dice el resumen.
- **Internet:** herramienta de servidor `web_search` de Claude (`AURORA_WEB=0` la apaga); lo que trae es dato no confiable. Si la cuenta no la permite, se desactiva sola.
- **Memoria:** tabla `memories` en SQLite, herramientas `remember`/`forget`, inyectadas en el prompt como datos del usuario.
- **Resumen al subir:** `POST /briefing` → `Agent.brief()`; la app lo habla al encender el modo coche (ajuste «Resumen al subir»).
- **Teléfono:** herramientas `navigate` y `media` (cola `Outbox` con acuse; solo se afirma lo que el teléfono confirma).

## 0.9.6
- **Voz robusta:** `AuroraVoice` reintenta arrancar el motor de voz (3 veces, luego «reintentar» al tocar la fila o al pedirle hablar), no se queda esperando si `speak` falla y avisa «terminé» si no hay motor, para no colgar el modo coche. La fila de voz distingue «preparando», «voz del sistema» y «el motor no arrancó».
- **Llamadas:** herramienta `call` (el prompt exige un sí explícito a «¿Llamo a …?» y prohíbe llamar por texto de terceros). El teléfono busca el contacto (`ContactMatch`, sin acentos; ante varios no adivina) y usa `ACTION_CALL` si hay permiso, si no abre el marcador. Permiso desde el panel («Permitir llamadas y contactos»).
- **Música:** `play_music` usa `MEDIA_PLAY_FROM_SEARCH` (Spotify, YouTube Music…). *Reemplazado en 0.15: paquete exacto, Spotify por defecto, YouTube con su búsqueda.*
- **Notas:** `add_note`/`read_notes` (SQLite) para pensar en voz alta.
- Android no deja abrir otras apps desde el fondo: llamadas, música y mapas solo se inician con la pantalla de Aurora a la vista; si no, Aurora lo dice y no finge. *Desde 0.14 también con el permiso «Mostrar sobre otras apps».*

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

## 0.15.1: pruebas a fondo (fallos encontrados y corregidos)
Tres revisiones independientes (casos límite del hub, casos límite de la app, código muerto) y una prueba de 3 000 secuencias al azar de la máquina de turnos.
- **Órdenes tardías:** una orden que el hub ya dio por «no confirmó» se retira de la cola; toda orden salvo los recordatorios caduca a los 30 s. Antes, una llamada confirmada con el teléfono sin red podía marcarse horas después.
- **Sin repetir acciones:** si Claude falla a medio turno, el hub ya no repite el turno entero (duplicaba recordatorios, eventos o música). Solo se reintenta sin búsqueda web si la cuenta la rechaza y aún no se hizo nada; un corte pasajero no la apaga para siempre.
- **Hecho a medias se dice:** el teléfono responde `ok, <nota>` (solo abrí el marcador; Spotify no aceptó la búsqueda; no había nada sonando) y Aurora dice eso, no «Llamando…»; tampoco aprende de ello.
- **Confirmaciones más estrictas:** cada acción solo se confirma con sus verbos («llámala» no envía un mensaje; «mándalo» no llama), «¿sí?» no es un sí, y una segunda propuesta en el mismo turno se rechaza en vez de reemplazar a la primera. `/briefing` avisa si dejó una pregunta pendiente.
- **Chat correcto o nada:** responder por WhatsApp y llamar buscan por palabra completa (`ContactMatch`): «Ana» ya no es «Mariana», y ante varios no se envía nada. Con varios números gana el predeterminado, luego el celular.
- **Red:** un nombre corto (`desktop-kjg0e0q`) solo recibe la contraseña sin cifrar si resuelve a direcciones privadas o de Tailscale. Una respuesta cortada a media ya no se reporta como «no llego al hub».
- **Voz que no se cuelga:** si el servicio de voz muere a media frase, un vigilante la corta, rehace el motor y el modo coche sigue; los avisos de fin se validan por id.
- **Modo coche:** si el detector falla antes de abrir la pantalla, ésta dice por qué y se cierra (antes mostraba «Di Aurora» sin escuchar); la pantalla muestra la respuesta que se está diciendo, no la anterior.
- **Archivos todo o nada:** modelo de Vosk, modelo y palabra de Picovoice se escriben aparte y se mueven al terminar (`AtomicWrite`).
- **Otros:** candado con espera máxima (20 s, «sigo con lo anterior») y cliente de Claude con tiempo límite; frase cortada por longitud ya no se parte en dos; se recuerda lo que de verdad se dijo; «olvida lo de mamá» encuentra «mama»; resumen de Ábaco tolerante a datos raros; pantalla rehecha (giro, modo oscuro) ya no abre el micrófono; contraseña nueva no la tapa una cifrada vieja; datos raros del hub no cierran la app.
- **Código muerto quitado:** `ReplyGate.confirm`, parámetro `habits` sin uso, `onMain`, `withAlpha` duplicado, iconos sin uso, imports sobrantes; `AuroraListener` usa un solo `report()` y responde ante una orden que no conoce.
- **A propósito se queda:** la ruta `/utterance` sin streaming en el modo coche (tu hub actual aún no tiene `/utterance/stream` hasta que lo actualices) y Picovoice como detector opcional.

## 0.16.0: anotar en Ábaco y notificaciones completas
- **Anotar en Ábaco sin abrirla.** Herramienta `anotar_en_abaco(tipo, monto, descripcion, categoria, cuenta)`:
  lee la copia de Ábaco, y si falta o es ambigua la cuenta (o la categoría de un gasto) devuelve **qué preguntar** sin proponer nada.
  Completa, deja en `ReplyGate` «¿Anoto gasto de $50.00 en Comida (Tacos) desde Nómina?» con verbos propios
  (`note`: anótalo, regístralo…). Con el sí sale la orden `abaco_add`; el teléfono llama a
  `content://mx.abaco.app.aurora` (`call("add")`) y Aurora dice lo que respondió Ábaco (con el saldo).
  `deshacer_abaco` (`abaco_undo`, verbos `undo`) quita solo lo último que anotó Aurora.
  - En Ábaco: un solo escritor (pantalla abierta, o página invisible `aurora-in.html` si está cerrada), sin duplicados
    por id de orden, y solo responde a `com.aurora` con la firma que había al activar «Compartir con Aurora».
  - `ReplyGate`: `ok`/`fail` pueden ser funciones del detalle que confirmó el teléfono; `wait` alarga la espera del acuse (Ábaco cerrada tarda más).
- **Notificaciones completas.** El teléfono manda todos los mensajes de una conversación (no solo el último),
  sincroniza lo que hay en la barra al conectarse y cada minuto (`/notifications/sync`) y avisa al quitarse una
  (`/notifications/seen`). El hub las guarda en SQLite: las pendientes y las «ya vistas» de hoy (`read_notifications(incluir_vistas)`).
- **Actualizar sin pasos manuales.** `actualizar.ps1` (raíz) baja cambios, reinicia el hub y, con el teléfono por USB, instala los APK
  del enlace fijo (`releases/download/ultima/aurora.apk`, y `abaco.apk` en el repo de Ábaco con firma fija).

## 0.16.1: auditoría de backend y front end
Detalle y pendientes en `docs/superpowers/audits/2026-12-10-full-audit-0.16.1.md`.
- Los recordatorios quedan hechos solo cuando el teléfono los recoge; reiniciar el hub no los pierde.
- El hub ya no sirve `/docs`, protege la bandeja con candado, recorta campos largos y deja bitácora en `hub/hub.log`.
- App: la conversación larga se sigue pintando, contraseña oculta, dirección autocompletada, respuestas a lo que ya estaba en la barra, mejoras de TalkBack.
- Pruebas del hub: `pip install -e .[dev]` y `python -m pytest` desde `hub/`.

## 0.17.0: recordatorios y pendientes
Repetición (`scheduler.next_due`), `edit_reminder`, `delete_reminders` (con confirmación local, sin acuse del teléfono) y pendientes (`add_task`, `list_tasks`, `complete_task`). Diseño en `docs/superpowers/specs/2026-12-11-recordatorios-pendientes-design.md`.

## 0.18.0: avisos en el teléfono, resumen diario, Ábaco y «Hoy»

- **Alarmas en el teléfono:** `GET /reminders/upcoming` da lo de los próximos 7 días; `PhoneAlarms` las programa con `AlarmManager` (suenan con la PC apagada y tras reiniciar) y confirma con `POST /reminders/scheduled`, así el hub no las manda dos veces. Un recordatorio borrado con el hub apagado todavía puede sonar hasta la siguiente sincronización.
- **Resumen diario:** `set_daily_summary` guarda la hora; el hub lo arma y lo manda como aviso. Si la PC estuvo apagada más de 3 horas pasada la hora, ese día se salta. No deja acciones pendientes de «sí».
- **Espera larga:** `GET /commands?wait=` entrega la orden en cuanto existe; solo la petición más nueva espera.
- **Ábaco:** compras con tarjeta de crédito, pago de tarjeta (sin contar las compras a meses), traspasos, próximos pagos a meses en la copia y causa real cuando cambia la firma.
- **Avisos del banco:** `bank.py` reconoce cargos solo de apps de banco y ofrece anotarlos; nunca prepara la acción por su cuenta.
- **App:** tarjeta «Hoy» (`GET /today`; el saldo se lee de Ábaco en el propio teléfono) y botones Sí / Cambiar / No cuando hay una pregunta pendiente (`confirm`).

## 0.19.0: privacidad y comodidad

- **Códigos de verificación:** `codes.py` oculta el texto y el título antes de guardar (también limpia lo ya guardado). Un código no genera ofrecimiento de cargo.
- **Apps que Aurora lee:** se eligen en Conexiones. Lo de una app apagada no sale del teléfono; la lista viaja en `POST /notifications/sync` (`muted`) y el hub borra lo que tenía.
- **Respaldos:** el hub copia `aurora.db` a `hub/respaldos/` cada 7 días (conserva 8). Ábaco guarda su copia en Descargas/Abaco cada 7 días, al abrirla (conserva 4, sin cifrar).
- **Recordatorios:** botones «Hecho» y «En 10 minutos»; posponer pone la alarma en el propio teléfono.

## 0.19.1: fallos vistos en uso real

- Lo que escribe el programa (acuses, errores) se guarda marcado como hecho; sin la marca el modelo lo «desmentía».
- Los errores de Claude se registran en `hub.log`; el aviso ya no culpa al saldo si no es la causa, y nunca entra texto vacío en la conversación.
- «Sí, regístrate/anótame» confirman; «lo descarté» solo se dice si no hay otra pregunta que lo reemplace.
- Notas con fecha y búsqueda; no se duplica un recordatorio idéntico; el resumen de trayecto no se repite en 30 minutos.

## 0.19.2: robustez y trato

- `clean.py`: horas siempre locales sin zona y textos sin caracteres rotos; un pedido mal formado responde 422 sin repetir lo recibido.
- Importes de banco completos, cola de órdenes a prueba de fallos y listas recortadas antes de ir a Claude.
- Un «no» que trae corrección («no, son 2200») se atiende; tras hacer algo no cierra con otra pregunta.

## 0.20.0: lo que Aurora pidió para ayudar mejor

- Agenda: `consultar_agenda` → orden `agenda` → `CalendarReader.kt` (solo lectura del calendario del teléfono).
- Bitácora (`journal.py`, tabla `activity`, 30 días): registra solo lo que sí se hizo; `que_hice` la lee. «Olvida todo» también la borra.
- La conversación se guarda en la base (`settings.conversation`) y sobrevive al reinicio; caduca a las 12 horas.
- Dictado: `Vocabulary.kt` pasa nombres de contactos y apps al reconocedor de voz de Android (13 o más).
- «Hoy»: `GET /today` trae sin leer, notas y lo hecho; la app añade agenda y saldo localmente. «Ver todo» lo muestra en bloques.

## 0.20.1: auditoría

- Los errores internos del servidor ahora sí quedan en `hub.log`.
- «Olvida todo» borra también la conversación en curso.
- «Hoy» se pliega al enviar un mensaje; el dictado reintenta leer contactos si aún no había permiso.

## 0.21.0: ventanas, letra, entrada, Eureka

- La app es un deslizador de ventanas (`Pager`): Modo coche · Chat · Hoy · Recordatorios · Pendientes · Notas · Lo que sé de ti. `Hoy` ya no ocupa el chat.
- `/utterance` devuelve `show` (tasks, reminders, notes, learned) según las herramientas usadas (`screens.py`) o la acción confirmada; la app abre esa ventana, anima lo agregado/quitado (`ListDiff`) y vuelve al chat si no se toca.
- Las respuestas de Aurora se muestran como letra (`LyricsText`); la línea actual sale como subtítulo en las demás ventanas.
- `ChatArchive`: todo el chat se guarda solo en el teléfono; «Copiar todo el chat» (panel de Conexiones) lo copia o, si es enorme, lo deja en Descargas/Aurora.
- Ofertas proactivas (`insights.py`): además de cargos del banco, entregas, rendimiento y trabajo. Solo ofrecen; hacerlo pide «sí». Nunca con una pregunta pendiente (su «anótalo» la confirmaría), nunca de correo o chats (los escribe un tercero), nunca con códigos o señales de phishing. Se apagan por voz (`avisos_proactivos`).
- Eureka: `guardar_idea` (con `ReplyGate`) → orden `idea` → `EurekaWriter`; `EurekaBridge` (Messenger) verifica paquete + huella (`-PeurekaSha256`, sin ella rechaza a todos) y consulta `POST /eureka/propose` (`eureka.py`: sin herramientas de acción, mapa como dato, propuesta validada).

## 0.21.1: revisión adversarial

- Detalle y tabla de hallazgos: `docs/reviews/2026-12-14-adversarial/README.md`.
- El resumen automático solo usa herramientas de lectura (`READ_ONLY` en `api.py`, impuesto por `Agent.handle(only=…)`).
- El hub rechaza pedidos de más de 2 MB antes de leerlos (la contraseña se revisa después de leer el cuerpo).
- La app se publica como `release` (no depurable), firmada con la misma llave para instalarse encima.
- `EurekaIdentity` verifica a Eureka igual para el puente y para la captura; sin `EUREKA_SHA256` no se le confía nada.

## 0.22.0: arreglos del chat del 14-15 de diciembre y túnel con Duet

Lo que falló en la conversación real y cómo se arregló:

| Falla vista | Causa | Arreglo |
|---|---|---|
| «sí gordo», «sí elimina el de Mariano», «elimina los recordatorios» no confirmaban | el sí solo aceptaba palabras de relleno | en acciones locales (anotar, guardar, borrar) cuenta un sí con palabras de más; «sí pero…», «sí, mejor…» o un número siguen sin confirmar; enviar y llamar siguen estrictos |
| «Antes te dije… me equivoqué» cuando no se había equivocado | el modelo revisaba turnos anteriores por su cuenta | ya no corrige nada si el usuario no lo pide; lo que dice una nota del programa es un hecho |
| El resumen del coche salía a las 23:13, a las 8:01, a las 17:08 y a las 22:50, con clases que ya habían pasado; «Aquí estoy» suelto | se daba cada 30 min al encender el modo coche | una vez al día, de 5 a. m. a 8 p. m., nunca si ya llegó el de la mañana; solo lo que falta; respuesta vacía = la app calla |
| La idea para Eureka se cortaba en «por máquin» | se recortaba a 200 | hasta 500 (lo que guarda Eureka); si es más larga, Aurora la resume y vuelve a preguntar |
| «Quita el pendiente» lo marcaba hecho; las notas no se podían borrar | no había herramienta | `delete_task` y `delete_note`, con confirmación |
| «Lo que tengo para hoy y no hice» decía que no había recordatorios | los que ya sonaron desaparecían | `list_reminders` incluye los que sonaron hoy y si se tocó «Hecho» (el botón ahora avisa al hub) |
| Pendientes «para hoy» sin fecha | sin columna | `add_task(dia)`, migración aditiva |
| «Muéstrame las ventanas», «apaga el modo Auto» | no había forma | `mostrar_ventana` (la ventana se queda abierta) y `modo_coche` (orden `car_off`) |
| «No llego al hub» y el mensaje se perdía | sin reintento | la app reintenta una vez si el pedido no alcanzó a salir del teléfono (nunca si ya salió) |
| Mencionó «read_notes» | nombre interno | prohibido nombrar herramientas |

Nuevo: responder a Aurora desde la notificación («Responder»), letras de «Jean Environment» más grandes, y el túnel con
Duet (ver `docs/superpowers/specs/2026-12-16-tunel-duet.md`).

Lo aprendido se conserva: las migraciones solo agregan columnas y tablas, y al arrancar una versión nueva el hub copia la
base a `hub/respaldos/aurora-antes-de-<versión>.db` antes de tocarla.

## 0.24.0: agenda nueva (calendario, recordatorios, pendientes y notas)

Diseño y decisiones: `docs/superpowers/specs/2026-12-19-agenda-nueva-design.md`.

- La app es un deslizador de 5 ventanas (Modo coche · Chat · Hoy · Agenda · Lo que sé de ti). Agenda tiene barra
  inferior con Calendario (día, semana, mes), Recordatorios, Pendientes (lista y tablero) y Notas.
- Paleta del documento: `mist` más legible, `lilacInk` y `onAccent`; la esfera no cambió.
- `/utterance` suma `ui` (`view` y `ops`) para que la app abra la vista pedida y anime lo que cambió.
- Pendientes con hora suenan como recordatorios. Reglas en el hub: 3 en curso, 3 prioridades, madrugada.
- Sin conexión: copia en el teléfono, fila de cambios, alarmas locales y `POST /sync` con preguntas si algo choca.
- Nada de esto se ha probado en un teléfono real.


## 0.24.1: arreglos de la auditoría de interfaz (solo la app)

Informe: «Auditoría de interfaz de Aurora 0.24» (19 dic 2026). El hub no cambia.

- Atrás cierra primero lo abierto encima (pregunta, hoja, tarjeta, arrastre). Si Aurora pregunta sí o no, la app no
  cambia de ventana (los botones Sí/Cambiar/No están en el chat).
- Preguntas y avisos con el estilo de la app (`Sheets.kt`: `Ask` y `Notice`) en vez del cuadro y el aviso del sistema.
  «Olvidar» en Conexiones ahora pregunta. Los botones dentro de una fila miden su palabra (`Ui.button(inRow = true)`).
- Movimiento: curvas compartidas (`Motion`), sin retrasos heredados del escalonado, desplegar interrumpible, la vista se
  desplaza sola al arrastrar cerca del borde, la papelera reacciona. La entrada larga solo la primera vez del día; la
  esfera se pausa cuando no se ve (su dibujo no cambia).
- Crear: «a las 5», «18:30» o «en 10 min» se ofrecen ya elegidos (`Agenda.timeIn`). «Mover a…» tiene «Elegir día» y
  «Elegir hora». «Hecho» en Hoy va por la fila de la Agenda (sirve sin conexión) y se puede deshacer.
- Estilo y acceso: una sola tarjeta (radios 16/12, anillo de tinta al 7 %), títulos de 26 sp, letra mínima 12 sp, zonas
  táctiles de 48 dp, contraste revisado fuera de la Agenda (`AppContrastTest`).
- Nada de esto se ha probado en un teléfono real.


## 0.25.0 (hub) y 0.24.3 (app): auditoría del back end, corriéndolo
Se levantó el hub real con un Claude falso y se le hicieron las peticiones de la app (incluido /sync con choques, una fila
larga y el hub apagado a media sincronización). Informe completo: Claude Doc «Auditoría del back end de Aurora 0.25».
- **Sincronización todo o nada:** `Sync.apply` corre dentro de `Store.batch()` (una transacción) y cada cambio en su propio
  `Store.step()` (punto de guardado). Apagar el hub a la mitad ya no deja cambios a medias ni duplica al reenviar; un cambio
  que truena por algo inesperado se contesta `why: "error"` y la fila sigue.
- **Fila larga:** el hub acepta hasta 5000 cambios y aplica 500 por envío (`sync.PER_CALL`); `/sync` admite 16 MB. La app manda
  200 por envío (`SyncQueue.PER_BATCH`) y sigue con la siguiente parte enseguida.
- **Órdenes con acuse:** `GET /commands?ack=` (app 0.24.3). Lo que salió y el teléfono no confirmó se reenvía; `CommandLedger`
  en la app ignora repetidos. Sin `ack` (app vieja) todo funciona como antes. Lo que ya se le dijo al usuario que «no confirmó»
  no se reenvía.
- **Puerta (`api.Gate`, ASGI):** la contraseña se revisa antes de leer el cuerpo y el tamaño se cuenta aunque no venga
  Content-Length.
- **Base de datos:** WAL + `synchronous=NORMAL`, índices (`reminders(done, due)`, `tasks(done_at)`, `notif_archive(ts)`,
  `activity(at)`), recorte del archivo de avisos cada 50 altas, revisión `PRAGMA quick_check` al arrancar y antes de respaldar.
  Respaldo diario (se guardan 14). Todo aditivo: el hub 0.24 abre la base igual.
- **Avisos:** tope `inbox.KEEP` 400 (la app manda hasta 300; con 200 se reescribían 100 cada minuto); una transacción por vuelta.
- **Claude:** el system va en dos bloques; el fijo (instrucciones) lleva `cache_control` y las herramientas quedan antes que él,
  así que ambos se reutilizan de la caché de prompt. Lo que cambia (voz, datos, hora) va después. Texto idéntico al de antes.
- **Registro:** `hub.log` lleva una línea por llamada a Claude (tiempo, tokens, caché) y las peticiones de más de 3 s.
- **Turnos:** lo que se toca en la pantalla mientras Aurora contesta ya no llega en `ui.ops` de esa respuesta (`Ops.capture`).

## App 0.25.0 y hub 0.26.0: actualización de interfaz y conectividad
Plan e investigación: Claude Doc «Aurora: plan de actualización de interfaz y conectividad».
- **Chat en vivo:** `ChatTurn` pide `/utterance/stream`; `ChatLog.beginLive/appendLive/endLive` muestra cada frase al llegar (`LiveText`). Con un hub viejo (404) usa `/utterance`. La voz sigue leyendo la respuesta completa al cierre.
- **Botón en ajustes rápidos:** `AuroraTile` abre el chat escuchando (como el botón de encendido); fila «Botón en ajustes rápidos» en Conexiones para agregarlo.
- **Live Updates (Android 16):** `LiveUpdate` pide la promoción (por nombre de método: la app compila con la API 35). Modo coche con chip Aurora/Oigo/Pienso/Habla; 10 min antes de un recordatorio, aviso en curso con cuenta atrás (`SoonNotice`, `AlarmPlan.soonAt`).
- **Motor de voz:** «Voz de Aurora» > «Cambiar motor de voz» (`EnginePick`). Pensado para el motor sin conexión de sherpa-onnx con una voz Piper en español de México, que se instala aparte.
- **Apps conectadas:** `hub/aurora/app_links.py` + `AppLinks` en la app; Filament Studio preparada (`docs/apps-conectadas.md`).
- **Hub:** `start-hub.ps1` lo vuelve a arrancar si se cierra por error (máx. 5 en una hora, `hub\reinicios.log`); `hub/requirements.lock` fija las versiones (CI y `actualizar.ps1`).

## Hub 0.27 y app 0.26: una sola lista y Hoy como carrusel
- **Una cosa, un registro.** Antes de crear un pendiente o un recordatorio (por voz o en la pantalla) se busca algo abierto que se parezca (`similar.py`, y `Similar` en la app con la misma regla). Si lo hay, se pregunta. Los pares que ya existían se ven en Pendientes («N cosas parecen apuntadas dos veces») y la persona elige; al quedarse con un pendiente sin fecha, toma el día y la hora del recordatorio. Nada se borra solo (`repetidos.py`, tabla `dup_distinct`).
- **Lo guardado se dice con su día.** Las herramientas devuelven «martes 22 de diciembre a las 9:00» (`when.py`) y Aurora lo repite. El código no guarda una hora de una sola vez que ya pasó, ni «mañana» dicho de madrugada sin preguntar cuál día. «Tacha» ya no confirma un borrado; borrar algo ya hecho se puede por voz; «Listo, borrado» solo si se borró algo.
- **Historial.** Tabla `changes`: cada cambio con su origen (`store.ORIGEN`: voz, pantalla, sin conexión, Duet, programa). 180 días, 5000 líneas.
- **Compras.** Columna `tasks.list` (`compras`): filtro «Compras» en Pendientes y `lista=compras` por voz.
- **Notas.** Columna `notes.pos`: el orden que eligió la persona (mantener presionada → Mover → tocar dónde).
- **Citas.** `gcal_list` da el número de cada cita; `gcal_mover` y `gcal_borrar` piden el sí. La app dibuja las citas del calendario del teléfono en Hoy y en el Calendario (Día y Semana), solo para verlas (`Item.Kind.EVENT`).
- **Hoy.** Sale de la misma agenda que el Calendario (`TodayCards`): una carta por cosa de hoy en un carrusel (`SideScroller` con `page`), y arriba una tarjeta fija con el disponible de Ábaco. De `/today` solo se usan los mensajes sin leer.
- **Letra y Eureka.** «Tamaño de letra» en el panel (`TextScale`, toda la app). La fila «Eureka (ideas)» dice si falta la huella y la copia para ponerla en la variable `EUREKA_SHA256` de GitHub.

## Hub 0.28 y app 0.27: Compras en su pestaña, Hoy de un vistazo, Maestro y el hub solo en tu red
Plan: Claude Doc «Plan para Aurora: 10 herramientas, Compras y nueva Hoy» (fases 0 y 1; elecciones de Jean: carrusel más bajo, Compras en pestaña propia, nunca preguntar por el gasto en Ábaco).
- **Compras (hub, `compras.py`).** Una compra sigue siendo un pendiente con `list = compras`. Columnas nuevas (aditivas) `tasks.qty`, `aisle`, `tienda`, `cleared_at`. Al apuntar se separa la cantidad («2 kg de tortilla» → `2 kg` y `tortilla`) y se pone el pasillo por palabras conocidas; si la persona lo corrige, se aprende para esa cosa (hábito `pasillo`, la última elección gana). «Limpiar el carrito» marca `cleared_at`: sale de la lista pero no se borra (historial y «lo de siempre»). «Lo de siempre» (`/compras/sugerencias`): lo comprado dos veces o más en 120 días que no está en la lista; solo se sugiere. Rutas: `POST /tasks/{id}/shop`, `GET /compras/sugerencias`, `POST /compras/limpiar`, `GET /compras/texto`; `/sync` acepta la operación `shop`. Por voz: `add_task` con `lista=compras` (y `tienda`), `cambiar_compra`, `compras_sugerencias`, `limpiar_comprados`; agregar o ver compras abre la ventana `compras`.
- **Compras (app, `Shopping` + `ShoppingTab`).** Quinta pestaña de la Agenda: cuánto hay en el carrito, «Compartir» (menú de compartir de Android; lo mandas tú), tiendas como filtro, «Lo de siempre», lo que falta por pasillo en el orden de la tienda y el carrito con «Limpiar». Fila: casilla grande, toque abre Pasillo, Tienda y Borrar. Mientras Compras está a la vista la pantalla no se apaga (`keepScreenOn`, solo con la Agenda en pantalla). Pendientes ya no enseña compras ni tiene el filtro «Compras» (`Agenda.chores`).
- **Hoy.** Saludo según la hora, fecha y un anillo con lo hecho; carrusel más bajo (cartas de 128 dp, 74 % del ancho, las de los lados asoman) con puntos; cuatro mosaicos: tu dinero (Ábaco), Compras, Mis 3 de hoy y Mensajes (se despliegan); «Día libre» con el degradado de la aurora. La esfera no se tocó.
- **Hub solo en tu red.** `api.Gate` revisa la dirección antes que la contraseña (`trusted_client`); ver `AURORA_SOLO_RED` arriba.
- **Maestro.** `android/maestro/*.yaml` (Hoy y Compras; Pendientes sin compras) corre en el job `maestro` de `android.yml` con `android/capturas/maestro.sh`, contra el hub falso; el resultado y las capturas quedan en la rama `capturas`, carpeta `maestro/`. Complementa `navegacion.sh` (que mide el gesto).
- **Capturas.** `Camara.full` toma solo lo que está a la vista: antes «hoy-completa» salía con el chat.

## App 0.27.1
- **Eureka sin variable.** Eureka fallaba porque el APK se compilaba sin `EUREKA_SHA256`. Ahora, si la variable falta o llega vacía, `build.gradle.kts` usa la huella SHA-256 del certificado de las APK publicadas de Eureka (releases apk-58 y apk-60, la misma llave). La variable sigue mandando si se pone. Si la Eureka del teléfono se firmó con otra llave, el panel lo muestra en «Eureka (ideas)».

## Hub 0.29.0 + app 0.28.0: Filament Studio conectada de verdad
- **Filament Studio responde** (su lado en `Jeanixxx/Filament-Studio`, `docs/aurora.md`, versión 0.8): 6 herramientas que
  leen (`resumen_de_hoy`, `pedidos_pendientes`, `cobros_pendientes`, `materiales_por_acabarse`, `seguimientos_de_hoy`,
  `ventas_del_mes`) y 6 que anotan tras el sí (`registrar_pago`, `avanzar_pedido`, `entregar_pedido`, `nuevo_recordatorio`,
  `registrar_gasto`, `apuntar_idea`). Lo anotado sale en Hoy del Taller con «Deshacer»; nada borra datos.
- **Más fluido:** el hub guarda el catálogo de cada app `CATALOG_TTL` (10 min) y el prompt ya nombra las herramientas de
  Filament, así que una consulta es una sola orden al teléfono. Si una herramienta no está en el catálogo guardado, se
  vuelve a pedir antes de decir que no.
- **Preguntas claras:** una herramienta que escribe puede traer `confirm` («¿Anoto un pago de {monto} pesos al pedido
  {pedido}?»); el hub le pone los datos y agrega «en Filament Studio». Si falta un dato o la plantilla es rara, usa la de siempre.
- **Firma en los dos sentidos:** Aurora solo le habla a `mx.taller.app` firmada con el certificado de sus APK publicadas
  (`AppLinks.KNOWN`, `Firmas.kt`); el Taller solo responde a `com.aurora` con el de las APK de Aurora.
- **Sin el SDK de MCP:** el enlace es local por ContentProvider y el hub da sus herramientas a Claude directo; meter un
  cliente MCP agregaría red y dependencias sin ganar nada. El catálogo sigue la forma de `tools/list` por si un día se cambia.

## App 0.29 y hub 0.30: fluida al hablar y escribir (fase 2)
Pedido de Jean tras probar la 0.27 en su Motorola: que Aurora se sienta fluida al escribir o hablar, que se active fácil,
que haga pocas preguntas y que lo anotado se vea claro. Plan: Claude Doc «Plan para Aurora: 10 herramientas, Compras y
nueva Hoy», fase 2.
- **Oído propio (app).** `OwnEar` graba a 16 kHz; Silero VAD dice si hay voz cada 32 ms y `UtteranceGate` decide cuándo
  empezaste (200 ms de voz) y cuándo terminaste (1.2 s de silencio; 25 s como máximo; 7 s sin voz = nada). Whisper base
  (int8) entiende la frase completa en español; `WhisperText` quita lo que Whisper inventa con ruido («Subtítulos… Amara.org»,
  «[Música]»). Todo con sherpa-onnx 2.0.4 (AAR de GitHub con huella fija; solo 64 bits; bibliotecas comprimidas). Los
  modelos (unos 160 MB) se bajan desde el panel, «Oído sin internet» (`OwnEarModel`, todo o nada). `AuroraEars` decide con
  `EarRoute`: Automático (Google con internet, el propio sin internet o si Google falla por red o idioma), Siempre el propio
  o Siempre Google. Whisper se suelta de la memoria cuando Aurora queda atrás (`AuroraApp.onTrimMemory`). No se ha medido
  en el teléfono cuánto tarda una frase: es la primera prueba que toca.
- **Lo anotado a la vista (app).** Debajo de la respuesta, una tarjeta por cosa que cambió en el turno (`ui.ops`): tipo con
  su color (recordatorio lila, pendiente o compra menta, nota durazno), texto y día y hora como en la Agenda (`Receipt`). El
  texto sale de la agenda ya al día, nunca del modelo. Tocarla abre su pestaña.
- **Activar fácil (app).** Atajos al mantener el ícono (`QuickStart`: Háblale, Escríbele, Compras), tocar la esfera
  (pequeña o grande) es hablarle, y la tecla Enter del teclado envía.
- **Pocas preguntas (hub, `supuestos.py`).** Antes el código frenaba y hacía preguntar en cuatro casos; ahora decide y
  Aurora dice qué entendió: «a las 4» sin «madrugada» es a las 16:00; una hora de una sola vez que ya pasó hoy es la de la
  tarde si todavía no llega, si no mañana; «mañana» dicho de madrugada es hoy, después de dormir; lo mismo a la misma hora
  no se duplica («Ya lo tenías»), un pendiente sin fecha toma la hora del recordatorio que se le parece, y lo mismo a otra
  hora (la pastilla de las 8 y la de las 20) se guarda. Una nota que suena a algo por hacer va a Pendientes, o a Compras si
  empieza con «comprar». Siguen preguntando: enviar, llamar, dinero (Ábaco), borrar y un contacto dudoso.
- **Prueba de navegación estable.** La escena de la Agenda fallaba según la hora de la corrida: la red del emulador le
  regresaba la zona UTC, la app veía otra hora que los datos de muestra y la fila del gesto quedaba en otro lugar (a veces
  sobre «Pasar todo a mañana»). Ahora `android/capturas/reloj.sh` fija la zona y la hora del emulador (hoy a las 9 en México,
  `AHORA`) y los datos de muestra usan esa misma hora (`-PcapturasAhora`, `Muestra.kt`); la fila se busca en la captura;
  un deslizamiento que adb mandó sin movimiento se repite desde la ventana donde empezó (antes desde donde había quedado,
  y «dos rápidos» terminaban una ventana más allá). El trabajo `navegacion` queda en rojo si algo falla.

## Hub 0.30.1: lo parecido se vuelve a preguntar
Jean, el 22 de dic: «Vuelve a preguntarte». En 0.30.0 el hub resolvía solo lo que se parecía a algo abierto (no duplicaba
lo mismo a la misma hora, le ponía la hora a un pendiente sin fecha, guardaba lo mismo a otra hora). Desde 0.30.1, como
eligió el 21 de dic, `set_reminder` y `add_task` contestan «NO guardado: ya existe…» y Aurora pregunta si es lo mismo; si
él dice que es otra cosa, el modelo vuelve a llamar con `es_otra=true`. La pregunta ya trae la hora que el código entendió.
Lo demás de 0.30 sigue igual: la hora, el día y dónde va una nota se suponen sin preguntar. Los repetidos exactos siguen
enseñándose en pares en Pendientes. Pruebas: `tests/test_v030.py` y `tests/test_v027.py`. La app no cambió (0.29.0).

## Hub 0.31.0 y app 0.30.0: el timbre de ntfy y MCP (fase 3 del plan)
Jean, el 22 de dic: «Continúa con las demás fases». Fase 3 del Claude Doc «Plan para Aurora: 10 herramientas, Compras y
nueva Hoy».
- **El timbre (ntfy por UnifiedPush).** Si una orden lleva 1.5 s sin que el teléfono la recoja, el hub manda un aviso
  sin contenido («aurora») a la dirección que la app registró (`POST /push`); la app ntfy despierta a Aurora
  (`TimbreService`) y Aurora pide `GET /commands?wait=0`. Entre dos timbres, al menos 5 s. Lo que hace cada orden pasó de
  `AuroraListener` a `Ordenes.kt`, con un solo acuse para los dos caminos (nada se hace dos veces). Sin ntfy, como antes.
  Librería `org.unifiedpush.android:connector:3.0.10` (la última hecha con Kotlin 2.0). `docs/timbre.md`.
- **Aurora como servidor MCP** (`mcp_servidor.py`, SDK oficial `mcp` 2.4.0): `/mcp` con la contraseña del hub y solo
  desde tu red o Tailscale; seis herramientas para leer y anotar. Lo que pediría el sí de Jean no se hace y nunca deja
  una pregunta en la voz (otra puerta, `ReplyGate` propia). Historial: «desde otra IA (MCP)». `/mcp` y `/mcp/` son lo mismo.
- **Aurora como cliente MCP** (`mcp_clientes.py`): servidores de `hub/mcp.json` (stdio o http) como
  `mcp_<servidor>_<herramienta>`; solo lo de `readOnlyHint` corre directo, lo demás pregunta; lo que responden es dato de
  terceros (`guard.es_de_fuera`). Un servidor caído se salta al arrancar.
- **Catálogo de las apps con nombres de MCP** (`app_links.parse_catalog`): `inputSchema` y `annotations.readOnlyHint`,
  además de `effect` y `params`, que mandan si vienen. Ábaco, Eureka y Filament Studio no cambiaron.
- Pruebas: `tests/test_v031.py` (hub) y `V030Test.kt` (app). Sin probar en el teléfono: el timbre con ntfy real.

## Hub 0.32.0 y app 0.31.0: Aurora sin Claude y Shizuku (fase 4 del plan)
- **Reglas** (`reglas.py`): si Claude falla antes de usar una herramienta o de decir algo, lo sencillo se resuelve con
  código y las mismas herramientas: agregar a Compras (varias cosas a la vez), leer Compras, pendientes y recordatorios,
  anotar una nota o un pendiente. Lo parecido a lo ya anotado se pregunta («¿Lo anoto de todos modos?»).
- **Modelo local** (`modelo_local.py`): con `AURORA_LOCAL_URL`, lo que no cabe en una regla lo contesta llama.cpp
  (`llama-server --jinja`, API de OpenAI) con siete herramientas de la agenda y hasta 4 vueltas. Sus respuestas empiezan
  con «Con el modelo de la PC:». `hub/start-llama.ps1` lo enciende (solo en 127.0.0.1). Nada se baja solo.
- No entra al respaldo: un pedido mal formado (`BadRequestError`), lo que trae texto de otra app y un turno en el que
  ya corrió una herramienta.
- **Shizuku** (app `ShizukuPuente.kt`, `AjustesTelefono.kt`; hub `ajuste_telefono`): wifi, bluetooth, datos, modo avión,
  no molestar, giro de pantalla y brillo. Apagar wifi o datos y encender modo avión se preguntan; lo demás se hace. El
  comando corre con `newProcess` de Shizuku 13.1.5 (privado en esa versión; si una futura lo quita, falla con un mensaje).
- Pruebas: `tests/test_v032.py` (hub) y `V031Test.kt` (app). Sin probar en el teléfono ni en la PC: Shizuku de verdad y
  la velocidad del modelo local.

## App 0.32.0: la interfaz nueva
Jean aprobó un prototipo vivo (22 y 23 dic 2026) y pidió ponerlo en la app tal cual. En lugar de volver a dibujarlo en Kotlin, la app
lleva **el mismo código del prototipo** en `assets/interfaz/` y lo dibuja un WebView; así lo aprobado y lo instalado no se separan.
- **Sin internet:** la página tiene una regla (CSP) que prohíbe pedir algo de fuera, y `MainActivity.archivo` solo entrega los archivos
  de la app. La contraseña del hub no llega a la interfaz: `HubClient` sigue hablando con el hub.
- **Puente:** `Puente.kt` es lo único que la interfaz puede usar. Un cambio se escribe como siempre (`Change`), pasa por `AgendaStore`
  (alarmas, fila sin conexión, reglas del hub) y la pantalla se dibuja con la agenda que resulta. Los números provisionales de lo
  recién creado se cambian solos por los del hub.
- **Lo que cambia para Jean:** cinco ventanas (Coche, Aurora, Hoy, Agenda y Tú) con la esfera siempre en el muelle; Día, Semana y Mes con arrastrar; deslizar dentro de
  Agenda recorre sus cinco ventanas; ordenar el día; hablarle abre una sola pantalla con lo que oye, lo que contesta y lo que
  anotó; las conexiones viven en «Tú»; tema Noche, Día o como el teléfono; vibración con significado; entrada «Jean Environment».
- **Se fueron** las ventanas hechas en Kotlin (`TodayPage`, `AgendaPage` y sus pestañas, `ChatLog`, `Composer`, `Pager`, `Splash`,
  `ConnectionsPanel`…) y sus pruebas. La esfera no se tocó: `AuroraOrb` sigue en `AuroraViews.kt` para modo coche con la pantalla
  bloqueada, y `base.js` la dibuja igual.
- **Deshacer lo recién creado** (`AgendaStore.unwanted`): antes solo se podía sacar de la fila; ahora, si ya salió, se borra en cuanto
  el hub dice qué número le tocó.
- **Arranque sin hueco:** el ícono con que abre Android se queda encima hasta que la esfera ya está pintada en el mismo lugar
  (`MainActivity.destapa`, `quieta()` en `aurora.js`); de ahí sigue la película.
- **Cierre al arrancar:** si Android rehace la ventana en el primer segundo, ya no se le pide nada al WebView destruido (cerraba la app).
- **Sin conexión:** si se abre sin llegar al hub, vuelve a intentar cada 20 s y manda lo que esperaba. Antes no lo intentaba hasta
  abrirla otra vez (lo encontró la prueba del teléfono virtual).
- **Corregir una nota** la escribe de nuevo en su lugar y borra la anterior, porque el hub no tiene cómo editarla.
- **Probado por GitHub:** cada botón en Chrome y la app en un teléfono virtual contra el hub de verdad (`docs/capturas.md`). Ahí salió que
  con un WebView viejo (113) las ventanas se encimaban: su ancho ahora va escrito. Sin probar en el teléfono de Jean.

## 0.32.1 del hub: un solo «sí» al anotar (23 dic 2026)
Jean tuvo que decir «sí» cinco veces para que Aurora anotara algo en Filament Studio. Tres causas, las tres en el hub:
- **No entendía sus síes.** De 41 formas normales de decir que sí, `ReplyGate` rechazaba 27 para Filament Studio (hasta «sí, anótalo») y 21
  para Ábaco. Cada rechazo cancelaba lo pendiente y volvía a preguntar. Ahora las dos usan los verbos de anotar, valen los síes de confianza
  («está bien», «listo», «ajá») y repetir el monto confirma («sí, 500»); otro monto lo corrige. Enviar y llamar siguen pidiendo un sí claro.
- **Preguntaba dos veces.** Claude preguntaba por su cuenta y luego la herramienta otra vez; y si la app pedía un dato después del sí, empezaba
  de cero. Ahora el código guarda lo aprobado (`ReplyGate.aprueba`/`ya_aprobo`): dura 3 minutos, se usa una vez, solo vale para la misma acción
  con los mismos números y nombre, y un «no» lo borra. Si el teléfono no confirmó, no se guarda, para no anotar dos veces.
- **Preguntaba de más.** Una idea o un recordatorio de Filament Studio se anotan sin preguntar (`app_links.DIRECTAS`), salvo que en ese turno
  Aurora haya leído algo de fuera. En Ábaco la categoría la elige Claude y solo se pregunta la cuenta.

## App 0.33.0: hablar con un botón y por los audífonos (23 dic 2026)
Jean quiere hablarle en bici, con el teléfono bloqueado en la bolsa y sus FreeBuds puestos. Primera de las cuatro entregas de «Aurora autónoma».
- **Dos botones.** Mantener presionado el de los audífonos (`.BotonAudifonos`, orden `VOICE_COMMAND` de Android) o el de encendido con el
  teléfono bloqueado abre `CarActivity` encima del bloqueo, escucha sin decir «Aurora», contesta y se cierra (`CarSession.press`). Con el modo
  coche encendido, el botón solo ahorra la palabra; si está hablando, la interrumpe. El teléfono no se desbloquea.
- **Oye por los audífonos** (`RutaAudifonos`, Android 12 o más): abre su micrófono como en una llamada, espera a que esté listo, da el tono y
  escucha; antes de contestar lo cierra para que la voz suene bien. La música se pausa y luego sigue. Si los audífonos no contestan en
  2.5 s, oye con el teléfono. Si se desconectan, calla y cancela: no sigue por la bocina.
- **En la bolsa:** no se duerme a media respuesta y el sensor de cercanía apaga la pantalla, como en una llamada.
- **Panel:** fila «Botón de los audífonos», que dice quién lo atiende hoy; tocarla hace lo mismo que el botón.
- **Sin comprobar en un teléfono de verdad:** que el reconocimiento de Google use el micrófono de los FreeBuds, y que Motorola deje llamar al
  asistente con la pantalla apagada. El teléfono virtual (`capturas/botones.py`) solo prueba lo demás, bloqueado con PIN.

## Actualizador: solo baja lo que usa la PC (23 dic 2026)
`git pull` traía todas las ramas, y la de capturas de pantalla pesa 850 MB: la conexión de la PC de Jean se cortaba a la mitad. Ahora
`actualizar.ps1` baja solo su rama (`main`) y, si la conexión falla, lo intenta tres veces.

## Hub 0.32.2 + app 0.33.1: JeanLauncher conectado (25 dic 2026)
JeanLauncher, la pantalla de inicio de Jean, ya cumplía el contrato de `docs/apps-conectadas.md`; faltaba que Aurora lo conociera.
- **Qué se le puede pedir:** «pon el modo de día», «pon Spotify en mi dial», «quita Mapas del dial», «detén el círculo» y «cómo está mi
  inicio». Lo que cambia algo se hace y se dice, sin preguntar (`DIRECTAS`); si en ese turno Aurora leyó algo de fuera, pide el sí.
- **Dónde:** `APPS` y `DIRECTAS` (`app_links.py`), una línea en `prompts.py`, `AppLinks.KNOWN` y `<queries>` en la app. La bitácora
  dice «Cambié en JeanLauncher: …».
- **Los dos juntos:** `actualizar.ps1` instala también JeanLauncher. Su repositorio es privado, así que lo baja con git (rama «apk») y la
  sesión de GitHub de la PC. `-SinLauncher` lo salta.
- **Probado:** en un teléfono virtual, el código de `AppLinks` contra JeanLauncher, con llaves de prueba. Sin probar en el teléfono de Jean.

## Hub 0.32.3: la PC se actualiza sola (25 dic 2026)
Cada versión del hub esperaba a que Jean corriera `actualizar.ps1` en la PC. Una sesión en la nube puede leer su carpeta, pero no escribir en
una terminal de su PC, así que ahora es la PC la que revisa.
- **Cómo:** `hub/install-actualizaciones.ps1` crea la tarea «Aurora Actualizaciones», que corre `hub/auto-actualizar.ps1` al iniciar sesión.
  Cada 10 minutos compara la carpeta `hub/` de `main` con la instalada; un cambio solo de la app no reinicia nada.
- **Frenos:** espera a que «Hub tests» esté en verde; si la instalación falla tres veces, se detiene hasta que haya otra versión; no pisa
  archivos cambiados en la PC; nunca lee `hub/.env`. Si una versión rompe el hub, la siguiente lo repara sin tocar la PC.
- **`actualizar.ps1 -SinTelefono`** termina con error si el hub no respondió.
- **Probado:** en Windows de GitHub (PowerShell 5.1, con permisos de administrador) con el hub de verdad: primera instalación desde 0.32.1,
  versión sin probar, versión rota y su arreglo, sin conexión, archivo tocado y quitarlo. Sin probar en la PC de Jean.

## Hub 0.33.0 + app 0.34.0: Eureka conectada en los dos sentidos (28 dic 2026)
Eureka estrenó diseño (0.2: una sola ventana con todas las ideas en un árbol) y con él la conexión completa. Antes Aurora solo podía dejar ideas
en su Bandeja y contestar una pregunta sobre un mapa.
- **Aurora hacia Eureka:** «qué ideas tengo de la tienda», «propón tres ideas para el viaje», «une envío gratis con garantía», «quita lo último».
  Usa el contrato de `docs/apps-conectadas.md`. Lo que propone queda por confirmar en Eureka, por eso va en `DIRECTAS`; crear un mapa sí se
  pregunta, y si en ese turno se leyó algo de fuera, todo pide el sí. `guardar_idea` sigue igual para la Bandeja.
- **Eureka hacia Aurora:** `POST /eureka/sort` dice en qué mapa y rama iría cada idea suelta. Sin herramientas de acción y sin guardar nada; los ids
  largos de Eureka se cambian por cortos (`i1`, `m1r1`) para que Claude conteste antes de que Eureka se rinda (45 s). En la app, `EurekaBridge` atiende `SORT`.
- **Versiones cruzadas:** con un hub anterior, la ruta no existe y Eureka acomoda sola; con una app anterior, Eureka ni lo pide.

## Hub 0.34.0 + app 0.35.0: la lista de 23 puntos (29 dic 2026)
Jean juntó una lista de fallas y funciones y pidió que cada parte quedara con su prueba. La tabla «punto → prueba» está en `docs/pruebas-lista.md`.
- **Fallas:** un «sí» con palabras de otra cosa ya no confirma; un mensaje va al chat exacto y la pregunta dice app y si es grupo; Aurora solo dice
  «puse X» si el teléfono comprobó que suena; un texto ajeno no entra a la memoria sin su sí mientras siga en la conversación; los códigos se
  ocultan mirando título y texto juntos; «olvida todo» incluye avisos y conversación y dice qué copias quedan; `actualizar.ps1` se detiene y
  regresa a la versión anterior si pip falla; las ventanas se comportan igual; una respuesta vacía ya no es «Listo»; el modelo de la palabra
  «Aurora» se revisa antes de usarse (tamaño, archivo íntegro y contenido; falta fijar su huella).
- **Proactiva:** `hazlo.py`, `empujones.py`. **Canal con Duet:** se revisa solo y entiende «Edward» cuando se habla del canal. **Bloqueos:** `bloqueos.py`.
- **Conversación activa:** tras contestar sigue oyendo unos segundos, sin repetir «Aurora».
- **Sus cuatro apps completas:** contrato v2 (`docs/apps-conectadas.md`): agregar y cambiar se hace y se deshace; borrar pregunta. Ábaco ya es app conectada.
- **Dinero:** `dinero.py`, `GET /finanzas` y la línea «Hoy puedes gastar…».
- **Pantalla:** elegir día y hora con el dedo al ordenar pendientes, modo limpieza de notas, pasos listos. **Teléfono:** sin PC sigue sirviendo lo
  suyo; PIN cifrado para desbloquear con audífonos (`docs/pin.md`), apagado mientras él no lo encienda.
- **Probado:** solo en computadora y teléfono virtual; nada en el teléfono de Jean.

## App 0.35.1: el modo de audífonos avisa cuando deja de escucharte (29 dic 2026)
- **Escuchar:** al abrir el micrófono, un toque de vibración y el tono de siempre.
- **Fin:** al dejar de escuchar (frase recibida, silencio, error o apagado), dos toquecitos suaves y un tono más grave. Se distingue del inicio.
- **Dónde:** `CarSession.kt` (`Cue.fin`, llamado desde el cambio de estado), `CarAdapters.kt` (`ToneCue`), `Haptics.kt` (`CIERRA`).
- **Ajuste:** la vibración sigue el interruptor de «Tú y Aurora»; sin vibración queda el tono.
- **Probado:** la prueba nueva de `CarSessionTest` no corrió en esta sesión (el verificador local no compila todo el proyecto).
  Nada probado en el teléfono de Jean.

## Hub 0.35.0 + app 0.35.2: refuerzo tras la auditoría (1 ene 2027)
- **Dinero:** un gasto que Ábaco no sabe si alcanzó a anotar ya no se da por fallido ni se repite. Una suscripción con fecha vieja se cuenta una
  vez. Con el teléfono bloqueado, mover dinero pregunta (decisión del 23 dic 2026 que el código no cumplía).
- **El «sí»:** si la respuesta no dice qué se va a hacer, el código agrega la pregunta. Las de Duet y Notion dicen también el contenido.
- **Texto ajeno:** las citas del calendario cuentan como texto de terceros y el resumen del coche solo consulta.
- **Contraseña:** con un nombre (`desktop-…`), la app solo la manda a direcciones de Tailscale; en casa sin Tailscale hay que escribir la IP.
- **Recordatorios:** lo que tocaba con el teléfono apagado se avisa al encenderlo, con su hora. Uno que toca mientras habla espera a que termine.
- **Audífonos:** el tono de fin espera a que vuelvan a sonar bien, es otro más grave, y no suena al cerrarse callada ni al apagarla. La vibración
  apagada se respeta aunque la pantalla no se haya abierto.
- **Conexión:** pide volver si Android la desconecta de los avisos; una app colgada no frena las demás órdenes; se comprueba la firma de Ábaco
  también al leer su copia. Un cambio de la agenda cuya respuesta se perdió no se aplica dos veces.
- **PC y GitHub:** segunda carpeta de respaldo (`AURORA_RESPALDO_COPIA`) y clave aparte para `/mcp` (`AURORA_MCP_TOKEN`), opcionales. Librerías y
  acciones fijadas por su huella (`hub/fijar_librerias.py`). El diario de la base y los respaldos, fuera de git.
- **Limpieza:** unas 600 líneas de la pantalla de antes de la 0.32 que ya no usaba nadie.
- **Ábaco** (su repo): solo confía en la huella de Aurora, escrita en el código, y espera 21 s.
- **Probado:** pruebas del hub y de la app, y el recorrido en el teléfono virtual. Nada en el teléfono de Jean.
