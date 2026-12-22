# Aurora: app Android

La app oye, habla y actúa en el teléfono; el que piensa es el hub (`hub/`). Kotlin con vistas hechas en código: no hay
layouts XML ni Compose. Un solo paquete, `com.aurora`, con todos los archivos juntos en
`app/src/main/java/com/aurora/`. Id de la app `com.aurora`, `minSdk` 26, `targetSdk` 34, compila con la API 35.
Versión: `versionName` y `versionCode` en `app/build.gradle.kts`.

Se compila en GitHub Actions (`.github/workflows/android.yml`) y se publica en https://github.com/jeanixxx/aurora/releases/download/ultima/aurora.apk. Es el APK `release`, firmado con la llave propia de Aurora (secretos `AURORA_KEYSTORE_B64` y `AURORA_KEYSTORE_PASSWORD`; el original vive fuera del repo, en `C:\Users\rosas\Aurora-llaves`). Huella SHA-256 del certificado, la que Eureka necesita: `5B:A7:34:97:A8:C3:DE:DD:A9:41:61:04:2D:FA:51:06:A4:83:33:2D:98:D7:DD:0B:32:BC:EE:63:E3:B1:38:5C`.

## Primer uso
1. Abre Aurora, acepta micrófono, calendario y notificaciones.
2. Toca el botón de conexiones (arriba a la derecha) y en "Hub de Aurora" escribe la contraseña (`AURORA_TOKEN`); la dirección ya viene con el nombre Tailscale del hub (`http://desktop-kjg0e0q:8765`).
3. "Notificaciones": da el acceso (Android puede pedir antes permitir "configuración restringida" en Info de la app, menú de tres puntos).
4. "Voz de Aurora": prueba la voz y cambia a otra si hay varias en español; descarga más desde los ajustes de voz de Android.
5. "Palabra «Aurora»": toca "Descargar la voz de la palabra" (40 MB, una vez, sin cuenta) y enciende el modo coche. Opcional, más preciso: clave de Picovoice + archivo `.ppn` (si están, tienen prioridad sobre Vosk).

Mapa completo, rutas y reglas: `docs/ARCHITECTURE.md`.

## Compilar y probar
Desde `android/` (Java 17 y Gradle 8.10.2; el repo no trae `gradlew`):
- Pruebas de lógica: `gradle testDebugUnitTest`.
- APK de prueba: `gradle assembleDebug`. El de `release` necesita la llave de firma, que solo tiene GitHub.
- Capturas de todas las ventanas: `gradle testDebugUnitTest -Pcapturas` (detalles en `docs/capturas.md`).
- Prueba de cambiar de ventana en un emulador: `capturas/navegacion.sh` (la corre GitHub en el trabajo «navegacion»).
- Recorridos de pantalla con Maestro: `maestro/*.yaml`, corridos con `capturas/maestro.sh` (trabajo «maestro» en GitHub; ver `docs/capturas.md`).
- `capturas/reintentar.sh <tareas>` es como lo llama GitHub: repite Gradle si Maven Central pide esperar.

## Mapa de archivos (`app/src/main/java/com/aurora/`)
Un archivo cuyo comentario dice «Sin Android» es lógica pura y se puede probar en la JVM; casi todos tienen su prueba en `src/test/java/com/aurora/`.

**Arranque y pantalla principal**
- `AuroraApp.kt`: lo que existe antes de cualquier pantalla. `MainActivity.kt`: pega las piezas (chat, barra, ventanas, panel).
- `Pager.kt`: deslizador de ventanas (Modo coche · Chat · Hoy · Agenda · Lo que sé de ti). `PageIndicator.kt`: sus puntos.
- `Splash.kt` (entrada), `WelcomeStage.kt` (saludo y sugerencias), `Greeting.kt` (saludo según la hora).
- `AuroraViews.kt`: vistas dibujadas a mano, entre ellas **`AuroraOrb`, la esfera de Aurora** (su dibujo no se cambia), `VoiceWave`, `GlyphView`, `StatusDot`, `SendMark`.

**Estilo compartido**
- `Theme.kt` (`Ui` y `Look`: piezas de interfaz), `Palette.kt` (colores de día y de noche, contraste AA probado), `TextScale.kt` (tamaño de letra),
  `Headline.kt`, `Sheets.kt` (`Ask` y `Notice`: preguntas y avisos con el estilo de la app), `Haptics.kt` (vibraciones con significado).

**Chat**
- `ChatLog.kt` (la conversación en pantalla; 0.29: tarjetas de lo anotado), `Receipt.kt` (0.29: qué dice cada tarjeta), `Composer.kt` (escribir y dictar; Enter envía), `ChatTurn.kt` (un turno con el hub, en vivo),
  `LiveText.kt`, `LyricsText.kt` (respuesta como letra), `ConfirmBar.kt` (botones Sí / Cambiar / No),
  `Conversation.kt` (historial compartido con el modo coche), `ChatArchive.kt` y `ChatExport.kt` (copiar todo el chat).

**Hoy y Agenda**
- `TodayPage.kt`, `TodayCards.kt`, `TodayText.kt`: la ventana Hoy (0.27: saludo, anillo de lo hecho, carrusel bajo con puntos y cuatro mosaicos: dinero de Ábaco, Compras, Mis 3 de hoy y Mensajes).
- `AgendaPage.kt` (la ventana con barra inferior de cinco pestañas), `CalendarTab.kt`, `RemindersTab.kt`, `TasksTab.kt` (ya sin compras), `ShoppingTab.kt` (Compras, 0.27), `NotesTab.kt`.
- `Shopping.kt`: lógica pura de Compras (pasillos en el mismo orden que `hub/aurora/compras.py`, «lo de siempre», texto para compartir).
- `Agenda.kt` (modelo `Item`, lógica pura), `AgendaStore.kt` (copia local para usarla sin conexión), `AgendaEdit.kt`
  (un cambio con el mismo vocabulario que `POST /sync`), `AgendaEvent.kt`, `BoardData.kt`, `Duplicates.kt` (pares repetidos).
- `AgendaKit.kt` (piezas de la agenda: `Motion` con las curvas de toda la app, `SwipeRow`, `CheckView`…), `SideScroller.kt`,
  `ListPage.kt`, `PageData.kt`, `ListDiff.kt`, `UiOps.kt` (qué animar según `ui.ops` del hub).
- `CalendarReader.kt` y `CalendarWriter.kt`: leer y crear citas en el calendario del teléfono.

**Voz y modo coche**
- `AuroraVoice.kt` (la única voz), `AuroraEars.kt` (el único oído), `SpeechText.kt`, `VoicePick.kt`, `EnginePick.kt` (motor de voz),
  `Vocabulary.kt` (nombres para el dictado).
- 0.29, oído propio sin internet: `OwnEar.kt` (graba, Silero VAD y Whisper con sherpa-onnx), `OwnEarModel.kt` (descarga los
  modelos, 160 MB), `EarRoute.kt` (qué oído usar), `UtteranceGate.kt` (cuándo terminaste de hablar), `WhisperText.kt` (limpia
  lo que inventa Whisper). La biblioteca sherpa-onnx 2.0.4 la baja Gradle con su huella a `app/libs/` (fuera de git).
- `QuickStart.kt` (0.29): atajos al mantener el ícono (Háblale, Escríbele, Compras).
- `CarVoiceService.kt` (servicio en primer plano), `CarSession.kt` (máquina de turnos, probada con miles de secuencias al azar),
  `CarAdapters.kt` (las piezas reales: hub, voz, foco de audio, Picovoice), `CarActivity.kt`, `CarPage.kt`, `CarScreen.kt`.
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
- `NotificationFilter.kt`, `NotificationText.kt`, `ReadApps.kt`, `AppFilter.kt`: qué avisos se leen y cómo.
- `Notifier.kt`, `NotificationReply.kt`, `ReminderActionReceiver.kt`, `PhoneAlarms.kt`, `AlarmPlan.kt`, `SoonNotice.kt`, `LiveUpdate.kt`: avisos y alarmas.
- `PhoneActions.kt` (llamar, música, mapas, abrir apps), `MusicApps.kt`, `ContactMatch.kt`, `ReplyExecutor.kt` (responder un chat ya confirmado).
- `ConnectionsPanel.kt`: el panel de conexiones y ajustes; `LearnedText.kt`: textos de «Lo que sé de ti».

**Apps de Jean**
- Ábaco: `AbacoReader.kt`, `AbacoWriter.kt`, `AbacoSnapshot.kt`. Eureka: `EurekaBridge.kt`, `EurekaIdentity.kt`, `EurekaTrust.kt`, `EurekaWriter.kt`.
- Apps conectadas al estilo MCP: `AppLinks.kt` y `AppLinkReply.kt` (contrato en `docs/apps-conectadas.md`). `Firmas.kt`: firmante actual de una app instalada (lo usan Eureka y las apps conectadas).
- `AtomicWrite.kt`: escribe archivos todo o nada (modelos de voz).

**Pruebas**
- `app/src/test/java/com/aurora/*Test.kt`: lógica pura; casi siempre `<Archivo>Test.kt`, y algunas por tema (`CarSessionFuzzTest`, `AppContrastTest`, `V026Test`, `V027Test`…).
- `app/src/test/java/capturas/`: Robolectric dibuja cada ventana con datos de muestra (`DatosDeMuestra.kt`, `HubFalso.kt`); solo con `-Pcapturas`.
- `capturas/` (aquí en `android/`): guiones del emulador (`emulador.sh`, `navegacion.sh`, `maestro.sh`, `hub_falso.py`, `reloj.sh`), GIF e índice para la rama `capturas`.
- `maestro/`: recorridos de Maestro (`hoy-y-compras.yaml`, `pendientes-sin-compras.yaml`).
