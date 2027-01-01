package com.aurora

import ai.picovoice.porcupine.PorcupineManager
import ai.picovoice.porcupine.PorcupineManagerCallback
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.io.File

/** Claves y archivos del modo coche. Viven solo en el teléfono, nunca en el repositorio. */
object CarPrefs {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE)
    fun accessKey(ctx: Context): String = prefs(ctx).getString("pv_key", "") ?: ""
    fun setAccessKey(ctx: Context, v: String) { prefs(ctx).edit().putString("pv_key", v.trim()).apply() }
    fun keywordFile(ctx: Context) = File(ctx.filesDir, "aurora.ppn")
    fun hasKeyword(ctx: Context) = keywordFile(ctx).let { it.exists() && it.length() > 0 }
    fun lastError(ctx: Context): String = prefs(ctx).getString("car_error", "") ?: ""
    fun setLastError(ctx: Context, v: String) { prefs(ctx).edit().putString("car_error", v).apply() }

    /** ¿Aurora da un resumen al encender el modo coche? Encendido por defecto. */
    fun briefing(ctx: Context) = prefs(ctx).getBoolean("briefing", true)
    fun setBriefing(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("briefing", on).apply()

    /** 0.35: ¿sigue escuchando unos segundos después de contestarte por voz? Encendido por defecto. */
    fun seguir(ctx: Context) = prefs(ctx).getBoolean("seguir", true)
    fun setSeguir(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("seguir", on).apply()

    /** Qué falta para encender el modo coche, o null si todo está listo (con Picovoice o con Vosk). */
    fun missing(ctx: Context): String? = when {
        WakeEngines.usingPicovoice(ctx) -> null
        VoskModel.ready(ctx) -> null
        VoskModel.downloading -> "Descargando la voz de la palabra: ${VoskModel.progress}%"
        else -> "Falta descargar la voz de la palabra (40 MB)"
    }
}

private val main = Handler(Looper.getMainLooper())

/** Detector de "Aurora" con Porcupine. Al detenerse suelta el micrófono por completo. */
class PorcupineWake(private val ctx: Context, private val onProblem: (String) -> Unit) : WakeEngine {
    private var manager: PorcupineManager? = null

    override fun start(onWake: () -> Unit) {
        stop()
        try {
            val model = File(ctx.filesDir, "porcupine_params_es.pv")
            if (!model.exists()) ctx.assets.open("porcupine_params_es.pv").use { i -> AtomicWrite.file(model) { o -> i.copyTo(o) } }
            manager = PorcupineManager.Builder()
                .setAccessKey(CarPrefs.accessKey(ctx))
                .setKeywordPath(CarPrefs.keywordFile(ctx).absolutePath)
                .setModelPath(model.absolutePath)
                .setSensitivity(0.6f)
                .setErrorCallback { e -> onProblem("El detector falló: ${e.message}") }
                .build(ctx, PorcupineManagerCallback { onWake() })
            manager?.start()
        } catch (e: Exception) {
            manager = null
            onProblem("No pude iniciar el detector: ${e.message}")
        }
    }

    override fun stop() {
        manager?.let { m ->
            runCatching { m.stop() }
            runCatching { m.delete() }
        }
        manager = null
    }
}

/** El modo coche escucha con el mismo oído que la pantalla. */
class AndroidSpeech(ctx: Context) : SpeechInput {
    private val ears = AuroraEars(ctx)

    override fun listen(onText: (String?) -> Unit, onError: (String) -> Unit) = oye(0, onText, onError)
    override fun listenCorto(ms: Long, onText: (String?) -> Unit, onError: (String) -> Unit) = oye(ms, onText, onError)

    private fun oye(ms: Long, onText: (String?) -> Unit, onError: (String) -> Unit) {
        val desde = SystemClock.elapsedRealtime()
        ears.listen(object : AuroraEars.Callbacks {
            override fun onLevel(v: Float) {}
            override fun onPartial(t: String) {}
            // un recordatorio leído en voz alta mientras seguía escuchando: eso lo dijo ella, no tú
            override fun onText(t: String?) = onText(if (ms > 0 && AuroraVoice.sonoDesde(desde)) null else t)
            override fun onError(code: Int, message: String) = onError(message)
        }, ms)
    }

    override fun cancel() = ears.cancel()
}

/** Habla con el hub como voz y deja cada turno en la conversación que muestra la pantalla. */
class HubAdapter(private val ctx: Context) : HubPort {
    /** 0.35: sin la PC, lo que el teléfono sabe hacer solo ([SinPc]). */
    private fun local(r: SinPc.Respuesta, done: (String, Boolean) -> Unit) {
        CarBus.startLive()
        Conversation.add(Conversation.Msg(false, r.texto, r.ok))
        done(r.texto, r.pregunta)
    }

    /** Frases en vivo: la voz empieza con la primera y el chat muestra la respuesta completa al cerrar. */
    override fun askStreaming(text: String, onSentence: (String) -> Unit, done: (String, Boolean) -> Unit) {
        Conversation.add(Conversation.Msg(true, text))
        CarBus.startLive()
        Thread {
            SinPcTelefono.antes(ctx, text)?.let { local(it, done); return@Thread }
            var closed: StreamLines.Done? = null
            var spoke = false
            val r = HubClient.callLines("/utterance/stream", pedido(text)) { line ->
                when (val e = StreamLines.parse(line)) {
                    is String -> { spoke = true; CarBus.addLive(e); onSentence(e) }   // la pantalla muestra lo que se dice
                    is StreamLines.Done -> closed = e
                }
            }
            val end = closed
            if (end != null) {
                CarBus.startLive()   // ya está en la conversación: desde aquí se muestra desde ahí
                Conversation.add(Conversation.Msg(false, end.reply, true))
                done(end.reply, end.awaiting)
            } else {
                // el hub no cerró bien (corte de red, hub viejo sin streaming): se dice lo que falte con un texto legible
                if (r.code == 404 && !spoke) { legacy(text, done); return@Thread }   // hub anterior: sin respuestas en vivo
                if (!spoke) SinPcTelefono.despues(ctx, text, r)?.let { local(it, done); return@Thread }
                val msg = if (r.code == 200) "Se cortó la conexión con el hub a media respuesta." else HubClient.explain(r.copy(ok = false))
                CarBus.startLive()
                Conversation.add(Conversation.Msg(false, msg, false))
                if (spoke) onSentence(msg)
                done(msg, false)
            }
        }.start()
    }

    /** 0.35.2: con el teléfono bloqueado el hub pregunta antes de mover dinero. */
    private fun pedido(text: String) = JSONObject().put("text", text).put("voice", true).put("bloqueado", Desbloqueo.bloqueado(ctx)).toString()

    override fun ask(text: String, done: (String, Boolean) -> Unit) {
        Conversation.add(Conversation.Msg(true, text))
        legacy(text, done)
    }

    private fun legacy(text: String, done: (String, Boolean) -> Unit) {
        HubClient.post("/utterance", pedido(text)) { r ->
            val reply = if (r.ok) runCatching { JSONObject(r.body).getString("reply") }.getOrDefault(r.body) else HubClient.explain(r)
            val awaiting = r.ok && runCatching { JSONObject(r.body).optBoolean("awaiting", false) }.getOrDefault(false)
            Conversation.add(Conversation.Msg(false, reply, r.ok))
            done(reply, awaiting)
        }
    }
}

/** Lee las líneas del hub: «{"s": frase}» mientras escribe y «{"done": true, "reply", "awaiting"}» al cerrar. */
object StreamLines {
    class Done(val reply: String, val awaiting: Boolean)

    /** Una frase, el cierre, o null si la línea no se entiende. */
    fun parse(line: String): Any? = runCatching {
        val o = JSONObject(line)
        when {
            o.has("s") -> o.getString("s")
            o.optBoolean("done", false) -> Done(o.optString("reply", ""), o.optBoolean("awaiting", false))
            else -> null
        }
    }.getOrNull()
}

/** Pide el resumen al subir al coche; no lo anota como si el usuario hubiera hablado. */
object Briefing {
    fun fetch(done: (String?) -> Unit) {
        HubClient.post("/briefing", "{}") { r ->
            // vacío = ya hubo resumen hoy (o es de noche): no se dice nada, ni siquiera «Aquí estoy»
            val text = if (r.ok) runCatching { JSONObject(r.body).getString("reply") }.getOrNull()?.takeIf { it.isNotBlank() } else null
            if (text != null) Conversation.add(Conversation.Msg(false, text))
            done(text)
        }
    }
}

/** El modo coche habla con la misma voz que el resto de la app. [falta]: cuánto tardan los audífonos en volver a sonar bien (0.33). */
class TtsSpeaker(ctx: Context, private val falta: () -> Long = { 0L }) : Speaker {
    @Volatile private var turno = 0
    init { AuroraVoice.init(ctx) }
    override fun say(text: String, done: () -> Unit) {
        val ms = falta()
        if (ms <= 0) { AuroraVoice.say(text, done); return }
        val t = ++turno
        main.postDelayed({ if (t == turno) AuroraVoice.say(text, done) }, ms)
    }
    override fun stop() { turno++; AuroraVoice.stop() }
}

/**
 * Foco de audio "suave": Spotify baja el volumen mientras Aurora escucha o habla, y lo recupera al soltarlo.
 * 0.33: con [pausa], Spotify se detiene y sigue al terminar: el micrófono de los audífonos ocupa el lugar de la música.
 */
class FocusAdapter(ctx: Context, private val pausa: () -> Boolean = { false }) : AudioFocusPort {
    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var req: AudioFocusRequest? = null
    private var detuvo = false

    override fun acquire() {
        if (req != null) return
        val detiene = pausa()
        // 0.35: Aurora la detuvo para oírte y seguirá sola al terminar: «pausa» o «siguiente» tienen que saberlo
        detuvo = detiene && am.isMusicActive
        if (detuvo) MusicaTelefono.enPausa = true
        val r = AudioFocusRequest.Builder(if (detiene) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .build()
        am.requestAudioFocus(r)
        req = r
    }

    override fun release() {
        req?.let { am.abandonAudioFocusRequest(it) }
        if (detuvo) MusicaTelefono.enPausa = false
        detuvo = false
        req = null
    }
}

/**
 * [enLlamada]: con el micrófono de los audífonos abierto, el tono va por el canal de la llamada o no se oye (0.33).
 * 0.35.1: además vibra. Abrir el micrófono: un toque y un tono agudo. Cerrarlo: dos toquecitos suaves y un tono grave,
 * para distinguir «ya me oye» de «ya no me oye». Respeta el ajuste de vibración de «Tú y Aurora».
 * 0.35.2: [falta], lo que tardan los audífonos en volver a sonar bien: el fin espera eso, y si Aurora ya contesta no suena encima.
 */
class ToneCue(private val ctx: Context, private val falta: () -> Long = { 0L }, private val enLlamada: () -> Boolean = { false }) : Cue {
    override fun beep() {
        Haptics.play(ctx, Haptics.Kind.LISTEN)
        tono(ToneGenerator.TONE_PROP_ACK, 150)
    }

    override fun fin() {
        Haptics.play(ctx, Haptics.Kind.CIERRA)
        main.postDelayed({
            if (CarBus.state != CarState.SPEAKING && CarBus.state != CarState.LISTENING) tono(ToneGenerator.TONE_PROP_NACK, 220)
        }, falta())
    }

    private fun tono(clase: Int, ms: Int) {
        runCatching {
            val g = ToneGenerator(if (enLlamada()) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC, 70)
            g.startTone(clase, ms)
            main.postDelayed({ g.release() }, 400)
        }
    }
}
