package com.aurora

enum class CarState { STOPPED, WAITING, LISTENING, THINKING, SPEAKING }

interface WakeEngine { fun start(onWake: () -> Unit); fun stop() }

/** [onText] recibe null si no se oyó nada. */
interface SpeechInput { fun listen(onText: (String?) -> Unit, onError: (String) -> Unit); fun cancel() }

/** [done] recibe la respuesta o un mensaje de error ya legible. */
interface HubPort { fun ask(text: String, done: (String) -> Unit) }

interface Speaker { fun say(text: String, done: () -> Unit); fun stop() }
interface AudioFocusPort { fun acquire(); fun release() }
interface Cue { fun beep() }

/**
 * Un turno de manos libres: palabra -> tono -> escuchar -> hub -> hablar -> volver a esperar.
 * Sin dependencias de Android para poder probarla en la JVM. Cada callback lleva la "generación"
 * en que nació: si se apagó o reinició el modo coche, sus resultados tardíos se descartan.
 */
class CarSession(
    private val wake: WakeEngine,
    private val input: SpeechInput,
    private val hub: HubPort,
    private val speaker: Speaker,
    private val focus: AudioFocusPort,
    private val cue: Cue,
    private val onState: (CarState) -> Unit,
) {
    var state: CarState = CarState.STOPPED
        private set
    private var gen = 0

    private fun set(s: CarState) { state = s; onState(s) }

    @Synchronized fun start() {
        if (state != CarState.STOPPED) return
        gen++
        set(CarState.WAITING)
        wake.start(onWakeFor(gen))
    }

    @Synchronized fun stop() {
        if (state == CarState.STOPPED) return
        gen++
        input.cancel()
        speaker.stop()
        wake.stop()
        focus.release()
        set(CarState.STOPPED)
    }

    private fun onWakeFor(g: Int): () -> Unit = { onWake(g) }

    @Synchronized private fun onWake(g: Int) {
        if (g != gen || state != CarState.WAITING) return
        wake.stop() // el micrófono pasa al reconocedor
        cue.beep()
        focus.acquire()
        set(CarState.LISTENING)
        input.listen({ text -> onText(g, text) }, { msg -> onSpeechError(g, msg) })
    }

    @Synchronized private fun onText(g: Int, text: String?) {
        if (g != gen || state != CarState.LISTENING) return
        if (text.isNullOrBlank()) { backToWaiting(); return }
        set(CarState.THINKING)
        hub.ask(text) { reply -> onReply(g, reply) }
    }

    @Synchronized private fun onSpeechError(g: Int, msg: String) {
        if (g != gen || state != CarState.LISTENING) return
        speak(g, msg)
    }

    @Synchronized private fun onReply(g: Int, reply: String) {
        if (g != gen || state != CarState.THINKING) return
        speak(g, reply)
    }

    private fun speak(g: Int, text: String) {
        set(CarState.SPEAKING)
        speaker.say(text) { onSpoken(g) }
    }

    @Synchronized private fun onSpoken(g: Int) {
        if (g != gen || state != CarState.SPEAKING) return
        backToWaiting()
    }

    private fun backToWaiting() {
        focus.release()
        set(CarState.WAITING)
        wake.start(onWakeFor(gen))
    }
}
