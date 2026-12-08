# Aurora: palabra de activación "Aurora" (modo coche) — plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (ejecución nativa elegida por el usuario). Steps use checkbox (`- [ ]`) syntax.

**Goal:** Con el modo coche encendido, decir "Aurora" inicia un turno de voz manos libres (tono, petición, hub, respuesta hablada) y Spotify baja de volumen solo mientras Aurora habla.

**Architecture:** Una máquina de estados pura (`CarSession`, sin Android) coordina puertos (`WakeEngine`, `SpeechInput`, `HubPort`, `Speaker`, `AudioFocusPort`, `Cue`) y se prueba en la JVM con dobles falsos. `CarVoiceService` (servicio en primer plano, tipo micrófono) conecta los puertos con Porcupine, `SpeechRecognizer`, `TextToSpeech`, `AudioManager` y `HubClient`. `MainActivity` añade una fila "Palabra «Aurora»" con clave, archivo `.ppn` y botón de encender.

**Tech Stack:** Kotlin, `ai.picovoice:porcupine-android:4.0.2` (API verificada en el .aar), JUnit 4, Gradle en CI.

**Spec:** `docs/superpowers/specs/2026-12-08-aurora-wake-word-design.md`

## Global Constraints
- targetSdk 34: el servicio usa `foregroundServiceType="microphone"` y se inicia solo desde la app visible; permisos `FOREGROUND_SERVICE` y `FOREGROUND_SERVICE_MICROPHONE`.
- Un solo dueño del micrófono: el detector se detiene mientras se escucha la petición y se reanuda al terminar el turno.
- Foco de audio: `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`, atributos de asistente; se suelta al terminar el turno.
- Micrófono del teléfono; no se fuerza el Bluetooth del coche.
- La AccessKey y el `.ppn` viven en el teléfono (SharedPreferences y `filesDir`), nunca en el repositorio. El modelo de idioma español `porcupine_params_es.pv` (Apache 2.0, del repositorio de Picovoice) va incluido en `assets/`.
- Textos de la app en español, sin emojis.
- El servicio no se reinicia solo si Android lo detiene; lo avisa en la notificación.

## Review Focus
- La palabra se oye mientras Aurora ya está atendiendo un turno: se ignora (no abre dos turnos).
- Nadie habla tras la palabra: vuelve a esperar sin llamar al hub ni leer nada.
- El hub no responde o devuelve error: Aurora lo dice en una frase corta y vuelve a esperar.
- El usuario apaga el modo coche a mitad de un turno: nada se habla después y el foco de audio se suelta.
- Respuesta tardía del hub tras apagar y volver a encender: no se lee en el turno nuevo.
- Falta la AccessKey o el `.ppn`: el modo coche no se enciende y la fila dice qué falta.

---

### Task 1: Máquina de estados `CarSession` + infraestructura de pruebas

**Files:**
- Create: `android/app/src/main/java/com/aurora/CarSession.kt`
- Test: `android/app/src/test/java/com/aurora/CarSessionTest.kt`
- Modify: `android/app/build.gradle.kts` (añadir `dependencies { testImplementation("junit:junit:4.13.2") }`), `.github/workflows/android.yml` (comando `gradle testDebugUnitTest assembleDebug --no-daemon`)

**Interfaces — Produces:**
```kotlin
enum class CarState { STOPPED, WAITING, LISTENING, THINKING, SPEAKING }
interface WakeEngine { fun start(onWake: () -> Unit); fun stop() }
interface SpeechInput { fun listen(onText: (String?) -> Unit, onError: (String) -> Unit); fun cancel() }  // onText(null) = no se oyó nada
interface HubPort { fun ask(text: String, done: (String) -> Unit) }  // done recibe respuesta o mensaje de error ya legible
interface Speaker { fun say(text: String, done: () -> Unit); fun stop() }
interface AudioFocusPort { fun acquire(); fun release() }
interface Cue { fun beep() }
class CarSession(wake: WakeEngine, input: SpeechInput, hub: HubPort, speaker: Speaker, focus: AudioFocusPort, cue: Cue, onState: (CarState) -> Unit) {
    val state: CarState
    @Synchronized fun start()
    @Synchronized fun stop()
}
```

- [ ] **Step 1: Write failing tests** (fakes que registran el orden de llamadas):
  - `happyPath`: start → WAITING; disparar wake → beep, focus.acquire, estados LISTENING→THINKING→SPEAKING→WAITING en ese orden; el hub recibió el texto dicho; el speaker dijo la respuesta; al terminar `focus.release` y el wake se reanudó (start llamado 2 veces).
  - `wakeWhileBusyIsIgnored`: segundo disparo durante LISTENING no llama a `input.listen` otra vez.
  - `silenceReturnsToWaitingWithoutHub`: `onText(null)` → hub no llamado, speaker no llamado, estado WAITING, foco liberado.
  - `speechErrorIsSpokenThenWaits`: `onError("No te escuché")` → speaker dijo ese mensaje, luego WAITING.
  - `hubErrorMessageIsSpoken`: `HubPort` devuelve "No llego al hub…" → se dice tal cual.
  - `stopMidTurnCancelsAndReleases`: stop durante THINKING → estado STOPPED, `focus.release`, `speaker.stop`, `input.cancel`, y una respuesta tardía del hub no llama a `speaker.say`.
  - `lateReplyAfterRestartIsIgnored`: stop, start, respuesta tardía del turno viejo → no se dice.
- [ ] **Step 2: Run** `cd android && gradle testDebugUnitTest --no-daemon` → FAIL (no compila: falta `CarSession`). Si Gradle no está disponible en este entorno, la ejecución real ocurre en CI (paso 5).
- [ ] **Step 3: Implement** `CarSession` con un contador de generación (`gen`) incrementado en `start()`/`stop()`; cada callback captura su `gen` y se descarta si cambió o si el estado ya no corresponde.
- [ ] **Step 4: Run** pruebas → PASS (en CI).
- [ ] **Step 5: Commit + push**; verificar que CI ejecuta las pruebas y compila.

### Task 2: Adaptadores Android y `CarVoiceService`

**Files:**
- Modify: `android/app/build.gradle.kts` (`implementation("ai.picovoice:porcupine-android:4.0.2")`), `android/app/src/main/AndroidManifest.xml`, `android/app/src/main/java/com/aurora/CarVoiceService.kt`
- Create: `android/app/src/main/java/com/aurora/CarAdapters.kt`, `android/app/src/main/assets/porcupine_params_es.pv` (descargado de `https://raw.githubusercontent.com/Picovoice/porcupine/master/lib/common/porcupine_params_es.pv`)

**Interfaces:**
- Consumes: puertos de Task 1; `HubClient.post("/utterance", json, done)`.
- Produces: `object CarPrefs { fun accessKey(ctx): String; fun setAccessKey(ctx, v); fun keywordFile(ctx): File  // filesDir/aurora.ppn; fun hasKeyword(ctx): Boolean; fun ready(ctx): Boolean }`; `CarVoiceService.start(ctx)` / `CarVoiceService.stop(ctx)` (companion) y `CarVoiceService.running: Boolean` (volátil).

- [ ] **Step 1: Implement** adaptadores en `CarAdapters.kt`: `PorcupineWake(ctx)` (copia el `.pv` de assets a `filesDir`, `PorcupineManager.Builder().setAccessKey().setKeywordPath().setModelPath().setSensitivity(0.6f).build(ctx, callback)`; `stop()` hace `stop()`+`delete()` para soltar el micrófono; errores a un callback de texto), `AndroidSpeech` (SpeechRecognizer en hilo principal, es-MX, primero preferir sin conexión y reintentar en línea ante códigos 12/13; silencios largos 2500/2000 ms), `HubAdapter`, `TtsSpeaker` (TextToSpeech propio, trozos por frases, `done` al terminar `aurora-last`), `FocusAdapter` (AudioFocusRequest ducking, USAGE_ASSISTANT), `ToneCue` (ToneGenerator corto).
- [ ] **Step 2: Implement** `CarVoiceService` (foreground tipo micrófono, canal de notificación "Modo coche", texto por estado: "Di «Aurora»", "Te escucho…", "Pensando…", "Hablando…", acción "Apagar"); crea `CarSession` con los adaptadores; si falta AccessKey/.ppn o Porcupine lanza excepción, se detiene y deja el motivo en una preferencia legible (`last_error`). Manifest: permisos y `<service android:name=".CarVoiceService" android:foregroundServiceType="microphone" android:exported="false"/>`.
- [ ] **Step 3: Verify** CI compila (`gradle testDebugUnitTest assembleDebug`).
- [ ] **Step 4: Commit + push.**

### Task 3: Fila "Palabra «Aurora»" en la app

**Files:**
- Modify: `android/app/src/main/java/com/aurora/MainActivity.kt`, `android/app/build.gradle.kts` (versionCode 9 / "0.9")

**Interfaces:** Consumes `CarPrefs`, `CarVoiceService.start/stop/running` (Task 2).

- [ ] **Step 1: Implement** `wakeRow` como quinta fila fija (ícono `Glyph.MIC`): estado `ON` "Escuchando «Aurora»" si `running`; `WARN` "Falta la clave de Picovoice" / "Falta el archivo de la palabra" / "Apagado. Tócala para configurar o encender". Al tocar: despliega un formulario con campo AccessKey, botón "Elegir archivo de la palabra" (`ACTION_OPEN_DOCUMENT`, copia a `CarPrefs.keywordFile`) y botón "Encender modo coche"/"Apagar modo coche". Encender exige `RECORD_AUDIO`; si no está listo, muestra qué falta. `refreshStatus()` refleja `running` y `last_error`.
- [ ] **Step 2: Verify + commit + push**; esperar CI verde y reportar el link del APK.
