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

    /** Qué falta para encender el modo coche, o null si todo está listo (con Picovoice o con Vosk). */
    /** ¿Aurora da un resumen al encender el modo coche? Encendido por defecto. */
    fun briefing(ctx: Context) = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE).getBoolean("briefing", true)
    fun setBriefing(ctx: Context, on: Boolean) = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE).edit().putBoolean("briefing", on).apply()

    fun missing(ctx: Context): String? = when {
        WakeEngines.usingPicovoice(ctx) -> null
        VoskModel.ready(ctx) -> null
        VoskModel.downloading -> "Descargando la voz de la palabra: ${VoskModel.progress}%"
        else -> "Falta descargar la voz de la palabra (40 MB)"
    }
}

private val main = Handler(Looper.getMainLooper())
private fun onMain(block: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) }

/** Detector de "Aurora" con Porcupine. Al detenerse suelta el micrófono por completo. */
class PorcupineWake(private val ctx: Context, private val onProblem: (String) -> Unit) : WakeEngine {
    private var manager: PorcupineManager? = null

    override fun start(onWake: () -> Unit) {
        stop()
        try {
            val model = File(ctx.filesDir, "porcupine_params_es.pv")
            if (!model.exists()) ctx.assets.open("porcupine_params_es.pv").use { i -> model.outputStream().use { o -> i.copyTo(o) } }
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

    override fun listen(onText: (String?) -> Unit, onError: (String) -> Unit) {
        ears.listen(object : AuroraEars.Callbacks {
            override fun onLevel(v: Float) {}
            override fun onPartial(t: String) {}
            override fun onText(t: String?) = onText(t)
            override fun onError(code: Int, message: String) = onError(message)
        })
    }

    override fun cancel() = ears.cancel()
}

/** Habla con el hub como voz y deja cada turno en la conversación que muestra la pantalla. */
class HubAdapter : HubPort {
    override fun ask(text: String, done: (String, Boolean) -> Unit) {
        Conversation.add(Conversation.Msg(true, text))
        HubClient.post("/utterance", JSONObject().put("text", text).put("voice", true).toString()) { r ->
            val reply = if (r.ok) runCatching { JSONObject(r.body).getString("reply") }.getOrDefault(r.body) else HubClient.explain(r)
            val awaiting = r.ok && runCatching { JSONObject(r.body).optBoolean("awaiting", false) }.getOrDefault(false)
            Conversation.add(Conversation.Msg(false, reply, r.ok))
            done(reply, awaiting)
        }
    }
}

/** Pide el resumen al subir al coche; no lo anota como si el usuario hubiera hablado. */
object Briefing {
    fun fetch(done: (String?) -> Unit) {
        HubClient.post("/briefing", "{}") { r ->
            val text = if (r.ok) runCatching { JSONObject(r.body).getString("reply") }.getOrNull() else null
            if (text != null) Conversation.add(Conversation.Msg(false, text))
            done(text)
        }
    }
}

/** El modo coche habla con la misma voz que el resto de la app. */
class TtsSpeaker(ctx: Context) : Speaker {
    init { AuroraVoice.init(ctx) }
    override fun say(text: String, done: () -> Unit) = AuroraVoice.say(text, done)
    override fun stop() = AuroraVoice.stop()
}

/** Foco de audio "suave": Spotify baja el volumen mientras Aurora escucha o habla, y lo recupera al soltarlo. */
class FocusAdapter(ctx: Context) : AudioFocusPort {
    private val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var req: AudioFocusRequest? = null

    override fun acquire() {
        if (req != null) return
        val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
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
        req = null
    }
}

class ToneCue : Cue {
    override fun beep() {
        runCatching {
            val g = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            g.startTone(ToneGenerator.TONE_PROP_ACK, 150)
            main.postDelayed({ g.release() }, 400)
        }
    }
}
