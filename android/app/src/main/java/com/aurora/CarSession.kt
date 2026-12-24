package com.aurora

enum class CarState { STOPPED, WAITING, LISTENING, THINKING, SPEAKING }

interface WakeEngine { fun start(onWake: () -> Unit); fun stop() }

/** [onText] recibe null si no se oyó nada. */
interface SpeechInput { fun listen(onText: (String?) -> Unit, onError: (String) -> Unit); fun cancel() }

/** [done] recibe la respuesta (o un error ya legible) y si el hub espera una contestación (p. ej. "¿lo envío?"). */
interface HubPort {
    fun ask(text: String, done: (reply: String, awaiting: Boolean) -> Unit)

    /** Igual que [ask], pero entrega cada frase en [onSentence] en cuanto está lista. Sin streaming, solo llega [done]. */
    fun askStreaming(text: String, onSentence: (String) -> Unit, done: (reply: String, awaiting: Boolean) -> Unit) = ask(text, done)
}

interface Speaker { fun say(text: String, done: () -> Unit); fun stop() }
interface AudioFocusPort { fun acquire(); fun release() }
interface Cue { fun beep() }

/**
 * 0.33: el camino del micrófono. [abre] avisa cuando ya se oye por los audífonos (enseguida si no hay) y [cierra] les devuelve
 * el sonido de la música: con Bluetooth clásico no caben los dos a la vez.
 */
interface RutaMic { fun abre(listo: () -> Unit); fun cierra() }

/** Sin audífonos: el micrófono del teléfono, que siempre está listo. */
object SinRuta : RutaMic { override fun abre(listo: () -> Unit) = listo(); override fun cierra() {} }

/**
 * Un turno de manos libres: palabra o botón -> tono -> escuchar -> hub -> hablar -> volver a esperar (o apagarse, si empezó con el botón).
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
    private val ruta: RutaMic = SinRuta,
    private val onState: (CarState) -> Unit,
) {
    var state: CarState = CarState.STOPPED
        private set
    private var gen = 0
    private var awaitingNext = false  // el hub espera una contestación: se escucha sin pedir la palabra otra vez
    private var followUps = 0
    private var silences = 0   // silencios seguidos mientras Aurora esperaba tu respuesta
    // respuesta en vivo: las frases se encolan y se leen una tras otra mientras el hub sigue escribiendo
    private val queue = ArrayDeque<String>()
    private var streamed = false
    private var talking = false
    private var replyDone = false
    // cada pregunta al hub es un turno: frases o cierres que lleguen tarde, repetidos o de otro turno se ignoran
    private var turn = 0
    private var answered = false
    private var palabra = false    // modo coche: al terminar se queda esperando «Aurora»; con el botón, al terminar se apaga
    private var abriendo = false   // el micrófono de los audífonos todavía no está listo

    private fun resetStream() { queue.clear(); streamed = false; talking = false; replyDone = false }

    private fun set(s: CarState) { state = s; onState(s) }

    companion object { const val MAX_FOLLOW_UPS = 6 }

    @Synchronized fun start() {
        palabra = true
        if (state != CarState.STOPPED) return   // a media conversación con el botón: la termina y se queda esperando la palabra
        gen++
        set(CarState.WAITING)
        wake.start(onWakeFor(gen))
    }

    @Synchronized fun stop() {
        if (state == CarState.STOPPED) return
        palabra = false
        corta()
        wake.stop()
        descansa()
    }

    /** 0.33: se presionó el botón de encendido o el de los audífonos: escucha sin pedir la palabra. Si está hablando, la interrumpe. */
    @Synchronized fun press() {
        when (state) {
            CarState.LISTENING, CarState.THINKING -> return   // ya te está atendiendo
            CarState.WAITING -> wake.stop()
            CarState.STOPPED -> gen++
            CarState.SPEAKING -> {
                gen++   // lo que falte de la respuesta vieja se descarta
                resetStream()
                speaker.stop()
                followUps = if (awaitingNext) maxOf(1, followUps) else 0   // si preguntaba algo, un silencio no abandona la pregunta
                awaitingNext = false
                silences = 0
            }
        }
        focus.acquire()
        escucha(gen)
    }

    /** 0.33: se desconectaron los audífonos con los que se estaba hablando: calla y cancela, para no seguir por la bocina. */
    @Synchronized fun sinAudifonos() {
        if (state == CarState.STOPPED || state == CarState.WAITING) return
        corta()
        descansa()
    }

    /** Deja sin efecto todo lo que estaba en camino. */
    private fun corta() {
        gen++
        abriendo = false
        resetStream()
        input.cancel()
        speaker.stop()
    }

    /** Abre el micrófono (el de los audífonos tarda un poco) y, cuando ya se oye, avisa con el tono y escucha. */
    private fun escucha(g: Int) {
        abriendo = true
        ruta.abre { onRuta(g) }
        if (abriendo) set(CarState.THINKING)
    }

    @Synchronized private fun onRuta(g: Int) {
        if (g != gen || !abriendo) return
        abriendo = false
        cue.beep() // aviso sonoro: con los ojos en el camino hay que saber que el micrófono se abrió
        set(CarState.LISTENING)
        input.listen({ text -> onText(g, text) }, { msg -> onSpeechError(g, msg) })
    }

    private fun onWakeFor(g: Int): () -> Unit = { onWake(g) }

    @Synchronized private fun onWake(g: Int) {
        if (g != gen || state != CarState.WAITING) return
        wake.stop() // el micrófono pasa al reconocedor
        focus.acquire()
        escucha(g)
    }

    @Synchronized private fun onText(g: Int, text: String?) {
        if (g != gen || state != CarState.LISTENING) return
        ruta.cierra()   // ya no se oye: los audífonos vuelven al sonido bueno para la respuesta
        if (text.isNullOrBlank()) { onSilence(g); return }
        silences = 0
        resetStream()
        val t = ++turn
        answered = false
        set(CarState.THINKING)
        hub.askStreaming(text, { s -> onSentence(g, t, s) }) { reply, awaiting -> onReply(g, t, reply, awaiting) }
    }

    /** Si Aurora esperaba tu respuesta, no se rinde al primer silencio: pregunta si sigues ahí y espera otra vez. */
    private fun onSilence(g: Int) {
        if (followUps == 0) { if (palabra) descansa() else speak(g, "No te oí. Presiona otra vez."); return }
        silences++
        if (silences == 1) {
            awaitingNext = true
            speak(g, "¿Sigues ahí? Te escucho.")
        } else {
            awaitingNext = false
            speak(g, "Está bien, lo dejamos aquí." + if (palabra) " Dime Aurora cuando quieras." else "")
        }
    }

    /** Un toque en la pantalla calla a Aurora y termina la conversación. */
    @Synchronized fun hush() {
        if (state != CarState.SPEAKING) return
        gen++
        resetStream()
        speaker.stop()
        descansa()
    }

    /** Dice algo por iniciativa propia (el resumen al subir al coche) si nadie está hablando con ella. */
    @Synchronized fun greet(text: String) {
        if (state != CarState.WAITING) return
        wake.stop()
        focus.acquire()
        awaitingNext = false
        speak(gen, text)
    }

    @Synchronized private fun onSpeechError(g: Int, msg: String) {
        if (g != gen || state != CarState.LISTENING) return
        ruta.cierra()
        speak(g, msg)
    }

    /** Llega una frase de la respuesta: Aurora empieza a hablar con la primera, sin esperar el final. */
    @Synchronized private fun onSentence(g: Int, t: Int, sentence: String) {
        if (g != gen || t != turn || answered || (state != CarState.THINKING && state != CarState.SPEAKING)) return
        streamed = true
        queue.addLast(sentence)
        if (state == CarState.THINKING) set(CarState.SPEAKING)
        if (!talking) sayNext(g)
    }

    private fun sayNext(g: Int) {
        val next = queue.removeFirstOrNull() ?: return
        talking = true
        speaker.say(next) { onChunkSpoken(g) }
    }

    @Synchronized private fun onChunkSpoken(g: Int) {
        if (g != gen || state != CarState.SPEAKING) return
        talking = false
        if (queue.isNotEmpty()) sayNext(g) else if (replyDone) finishSpeaking(g)
    }

    @Synchronized private fun onReply(g: Int, t: Int, reply: String, awaiting: Boolean) {
        if (g != gen || t != turn || answered || (state != CarState.THINKING && state != CarState.SPEAKING)) return
        answered = true
        awaitingNext = awaiting
        if (!streamed) { speak(g, reply); return }   // sin frases en vivo (error, confirmación): se lee completa
        replyDone = true
        if (!talking && queue.isEmpty()) finishSpeaking(g)
    }

    private fun finishSpeaking(g: Int) {
        resetStream()
        onSpoken(g)
    }

    private fun speak(g: Int, text: String) {
        set(CarState.SPEAKING)
        speaker.say(text) { onSpoken(g) }
    }

    @Synchronized private fun onSpoken(g: Int) {
        if (g != gen || state != CarState.SPEAKING) return
        if (awaitingNext && followUps < MAX_FOLLOW_UPS) { // contestar "sí/no" sin decir "Aurora" otra vez
            awaitingNext = false
            followUps++
            escucha(g)
        } else {
            descansa()
        }
    }

    /** Se acabó la conversación: en modo coche vuelve a esperar la palabra; si empezó con el botón, se apaga. */
    private fun descansa() {
        awaitingNext = false
        followUps = 0
        silences = 0
        ruta.cierra()
        focus.release()
        if (palabra) { set(CarState.WAITING); wake.start(onWakeFor(gen)) } else { gen++; set(CarState.STOPPED) }
    }
}
