# Aurora: app Android

La app oye, habla y actúa en el teléfono; el que piensa es el hub (`hub/`). Desde 0.32 la pantalla es HTML, CSS y JavaScript
que viene dentro de la app (`app/src/main/assets/interfaz/`), dibujada por un WebView que no abre nada de internet. Lo demás es
Kotlin en un solo paquete, `com.aurora`, con todos los archivos juntos en `app/src/main/java/com/aurora/`. Id de la app `com.aurora`, `minSdk` 26, `targetSdk` 34, compila con la API 35.
Versión: `versionName` y `versionCode` en `app/build.gradle.kts`.

Se compila en GitHub Actions (`.github/workflows/android.yml`) y se publica en https://github.com/jeanixxx/aurora/releases/download/ultima/aurora.apk. Es el APK `release`, firmado con la llave propia de Aurora (secretos `AURORA_KEYSTORE_B64` y `AURORA_KEYSTORE_PASSWORD`; el original vive fuera del repo, en `C:\Users\rosas\Aurora-llaves`). Huella SHA-256 del certificado, la que Eureka necesita: `5B:A7:34:97:A8:C3:DE:DD:A9:41:61:04:2D:FA:51:06:A4:83:33:2D:98:D7:DD:0B:32:BC:EE:63:E3:B1:38:5C`.

## Primer uso
1. Abre Aurora, acepta micrófono, calendario y notificaciones.
2. En «Tú» abre «Hub de Aurora» y escribe la contraseña (`AURORA_TOKEN`); la dirección ya viene con el nombre Tailscale del hub (`http://desktop-kjg0e0q:8765`).
3. "Notificaciones": da el acceso (Android puede pedir antes permitir "configuración restringida" en Info de la app, menú de tres puntos).
4. "Voz de Aurora": prueba la voz y cambia a otra si hay varias en español; descarga más desde los ajustes de voz de Android.
5. "Palabra «Aurora»": toca "Descargar la voz de la palabra" (40 MB, una vez, sin cuenta) y enciende el modo coche. Opcional, más preciso: clave de Picovoice + archivo `.ppn` (si están, tienen prioridad sobre Vosk).

Mapa completo, rutas y reglas: `docs/ARCHITECTURE.md`.

## Compilar y probar
Desde `android/` (Java 17 y Gradle 8.10.2; el repo no trae `gradlew`):
- Pruebas de lógica: `gradle testDebugUnitTest`.
- APK de prueba: `gradle assembleDebug`. El de `release` necesita la llave de firma, que solo tiene GitHub.
- La interfaz sin teléfono: `python3 pruebas-interfaz/acciones.py` toca cada botón; `capturas.py <carpeta>` retrata cada ventana (`docs/capturas.md`).
- En un teléfono virtual: `python3 capturas/recorrido.py <apk> <carpeta>`, contra el hub de verdad con datos inventados (`hub_de_prueba.py`). Lo corre GitHub.
- `capturas/reintentar.sh <tareas>` es como lo llama GitHub: repite Gradle si Maven Central pide esperar.

## Mapa de archivos (`app/src/main/java/com/aurora/`)
Un archivo cuyo comentario dice «Sin Android» es lógica pura y se puede probar en la JVM; casi todos tienen su prueba en `src/test/java/com/aurora/`.

**La interfaz** (`app/src/main/assets/interfaz/`, 0.32)
- `index.html` (las capas, sin lógica), `app.css` (colores de noche y de día, tamaños, movimiento), `literata.woff2` (la letra; licencia al lado).
- `datos.js` (`D`: lo que se dibuja, y el reloj), `puente.js` (`N`: leer, cambiar y deshacer en el teléfono; `C`: cómo se escribe cada cambio),
  `base.js` (íconos, fechas, vibración, animaciones, ventanas y muelle), `ventanas.js` (cada ventana), `calendario.js` (Día, Semana y Mes),
  `aurora.js` (la entrada, hablar y agregar escribiendo), `ordenar.js` (ordenar el día y el «mazo»: una cosa a la vez), `limpiar.js` (limpiar notas), `hojas.js` (lo que sube desde abajo), `gestos.js` (dedo, botones `A`,
  avisos del teléfono `FROM` y regresar).
- Todo cambio pasa por `N.cambiar` y se dibuja con lo que contesta `AgendaStore`: la pantalla no guarda nada por su cuenta.
- `#p-agenda` y `.page` llevan su ancho escrito: con un WebView viejo (113), sin él las ventanas se enciman.

**Arranque y pantalla principal**
- `AuroraApp.kt`: lo que existe antes de cualquier pantalla. `MainActivity.kt`: el WebView, los permisos, el teclado y «regresar».
- `Puente.kt`: lo que la interfaz puede pedir. `Interfaz.kt`: la agenda y los cambios en JSON (lógica pura, con prueba).
- `Gasto.kt` (0.35, sin Android): cuándo preguntarle al hub cuánto se puede gastar hoy, y qué respuesta sirve. Lo pide `Hoy.kt`.
- `Paso.kt` (0.35, sin Android: a quién y a qué número, con la lada de México) y `PasoTelefono.kt` (abre el chat, llama o navega): el botón listo de un pendiente.
- `Charla.kt` (oír, mandar al hub y hablar), `Hoy.kt` (lo de Hoy y lo que sabe de usted), `Conexiones.kt` (hub, avisos, voz, palabra, coche y ajustes).
- `AuroraViews.kt`: **`AuroraOrb`, la esfera de Aurora en modo coche** (su dibujo no se cambia); la interfaz tiene el mismo dibujo en `base.js`.
- `Greeting.kt` (saludo según la hora).

**Estilo compartido**
- `Theme.kt` (`Look`: noche, día o como el teléfono; barras del sistema), `Palette.kt` (colores de modo coche), `TextScale.kt` (tamaño de letra),
  `Vibra.kt` y `Haptics.kt` (vibraciones con significado).

**Conversación**
- `Receipt.kt` (0.29: qué dice cada tarjeta de lo anotado), `ChatTurn.kt` (un turno con el hub, en vivo), `LyricsText.kt`,
  `Conversation.kt` (historial compartido con el modo coche), `ChatArchive.kt` y `ChatExport.kt` (copiar todo el chat).

**Hoy y Agenda**
- `TodayCards.kt`, `Shopping.kt` (pasillos en el mismo orden que `hub/aurora/compras.py`, «lo de siempre», texto para compartir).
- `Agenda.kt` (modelo `Item`, lógica pura), `AgendaStore.kt` (copia local para usarla sin conexión), `AgendaEdit.kt`
  (un cambio con el mismo vocabulario que `POST /sync`), `AgendaEvent.kt`, `Duplicates.kt` (pares repetidos), `PageData.kt`, `UiOps.kt`.
- `CalendarReader.kt` y `CalendarWriter.kt`: leer y crear citas en el calendario del teléfono.

**Voz y modo coche**
- `AuroraVoice.kt` (la única voz), `AuroraEars.kt` (el único oído), `SpeechText.kt`, `VoicePick.kt`, `EnginePick.kt` (motor de voz),
  `Vocabulary.kt` (nombres para el dictado: los fijos, como Duet o Eureka, van primero).
- `Seguir.kt` (0.35, sin Android): cuánto sigue escuchando después de contestar y con qué palabras se termina. Se apaga en Conexiones.
- 0.29, oído propio sin internet: `OwnEar.kt` (graba, Silero VAD y Whisper con sherpa-onnx), `OwnEarModel.kt` (descarga los
  modelos, 160 MB), `EarRoute.kt` (qué oído usar), `UtteranceGate.kt` (cuándo terminaste de hablar), `WhisperText.kt` (limpia
  lo que inventa Whisper). La biblioteca sherpa-onnx 2.0.4 la baja Gradle con su huella a `app/libs/` (fuera de git).
- `QuickStart.kt` (0.29): atajos al mantener el ícono (Háblale, Escríbele, Compras).
- `CarVoiceService.kt` (servicio en primer plano), `CarSession.kt` (máquina de turnos, probada con miles de secuencias al azar),
  `CarAdapters.kt` (las piezas reales: hub, voz, foco de audio, Picovoice), `CarActivity.kt` (la pantalla), `CarScreen.kt` (qué dice).
- `Audifonos.kt` (qué audífonos usar y qué dice el panel, sin Android) y `RutaAudifonos.kt` (abre y cierra su micrófono). Los botones entran
  por `CarActivity` (0.33).
- `VoskWake.kt` y `WakeText.kt`: detector de la palabra «Aurora». `AuroraAssistant.kt`: para aparecer como asistente de Android.
  `AuroraTile.kt`: botón en ajustes rápidos.

**Hub, notificaciones y órdenes**
- `HubClient.kt` (cliente HTTP), `HubUrlPolicy.kt` (http solo en red privada o Tailscale), `TokenCipher.kt` (contraseña cifrada con el Keystore).
- `AuroraListener.kt`: manda los avisos al hub y mantiene abierto `GET /commands`; `Ordenes.kt` (0.30) hace cada orden,
  venga por esa espera o por el timbre, con un solo `CommandLedger.kt` (acuses, sin repetidos).
- `Timbre.kt` (0.30): el timbre de ntfy por UnifiedPush (`TimbreService` despierta a Aurora; `TimbreElige.kt`, sin Android,
  elige distribuidor y el texto del panel). `docs/timbre.md`.
- `ShizukuPuente.kt` (0.31): ajustes del teléfono con Shizuku (estado, permiso, correr); `AjustesTelefono.kt`, sin
  Android, es la lista cerrada de comandos y el texto del panel. `docs/shizuku.md`.
- 0.35, desbloquear con sus audífonos (`docs/pin.md`): `Desbloqueo.kt` envuelve las órdenes que necesitan la pantalla; `PinDecide.kt` (cuándo) y
  `PinGuardian.kt` (que siempre se vuelva a bloquear), sin Android; `PinGuardado.kt` (el PIN cifrado) y `PinHoja.kt` (donde se escribe).
- `NotificationFilter.kt`, `NotificationText.kt`, `ReadApps.kt`, `AppFilter.kt`: qué avisos se leen y cómo.
- `Notifier.kt`, `NotificationReply.kt`, `ReminderActionReceiver.kt`, `PhoneAlarms.kt`, `AlarmPlan.kt`, `SoonNotice.kt`, `LiveUpdate.kt`: avisos y alarmas.
- `PhoneActions.kt` (llamar, mapas, abrir apps), `ContactMatch.kt` (a quién llamar), `ReplyExecutor.kt` (responder un chat ya confirmado) y
  `Chats.kt` (0.35, sin Android: a cuál chat va, solo con el nombre exacto y su app; orden «chats»).
- Música (0.35): `Musica.kt`, sin Android, decide qué intentar, comprueba que suene y arma el acuse (`ok|sonando=Título — Artista`);
  `MusicaTelefono.kt` mira y maneja los reproductores en su propio hilo y guarda los últimos 30 intentos (Conexiones, «Música»). `MusicApps.kt`: las apps.
- Sin la PC (0.35): `SinPc.kt`, sin Android, entiende pausa, siguiente, volumen, llamar, linterna, hora y notas cuando el hub no contesta, y
  `PcViva` recuerda si contesta; `SinPcTelefono.kt` lo hace. Lo usan `Charla` y `HubAdapter`.
- `LearnedText.kt`: textos de «Lo que sé de usted».

**Apps de Jean**
- Ábaco: `AbacoReader.kt`, `AbacoWriter.kt`, `AbacoSnapshot.kt`. Eureka: `EurekaBridge.kt`, `EurekaIdentity.kt`, `EurekaTrust.kt`, `EurekaWriter.kt`.
- Apps conectadas al estilo MCP: `AppLinks.kt` y `AppLinkReply.kt` (contrato en `docs/apps-conectadas.md`). `Firmas.kt`: firmante actual de una app instalada (lo usan Eureka y las apps conectadas).
- `AtomicWrite.kt`: escribe archivos todo o nada (modelos de voz).

**Pruebas**
- `app/src/test/java/com/aurora/*Test.kt`: lógica pura; casi siempre `<Archivo>Test.kt`, y algunas por tema (`CarSessionFuzzTest`, `V026Test`, `V027Test`…).
  `InterfazEstiloTest` revisa el contraste de `app.css` y que la interfaz no pida nada de fuera.
- `pruebas-interfaz/` (aquí en `android/`): la interfaz en Chrome con un teléfono de mentira (`nativo.js`).
- `capturas/`: el teléfono virtual (`recorrido.py`, `telefono.py`), el hub con datos inventados (`hub_de_prueba.py`) y el índice de la rama `capturas`.
