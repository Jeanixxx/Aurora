package com.aurora

import ai.picovoice.porcupine.PorcupineManager
import ai.picovoice.porcupine.PorcupineManagerCallback
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** Claves y archivos del modo coche. Viven solo en el teléfono, nunca en el repositorio. */
object CarPrefs {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE)
    fun accessKey(ctx: Context): String = prefs(ctx).getString("pv_key", "") ?: ""
    fun setAccessKey(ctx: Context, v: String) { prefs(ctx).edit().putString("pv_key", v.trim()).apply() }
    fun keywordFile(ctx: Context) = File(ctx.filesDir, "aurora.ppn")
    fun hasKeyword(ctx: Context) = keywordFile(ctx).let { it.exists() && it.length() > 0 }
    fun lastError(ctx: Context): String = prefs(ctx).getString("car_error", "") ?: ""
    fun setLastError(ctx: Context, v: String) { prefs(ctx).edit().putString("car_error", v).apply() }

    /** Qué falta para encender el modo coche, o null si todo está listo. */
    fun missing(ctx: Context): String? = when {
        accessKey(ctx).isEmpty() -> "Falta la clave de Picovoice"
        !hasKeyword(ctx) -> "Falta el archivo de la palabra"
        else -> null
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

/** Reconocimiento de la petición tras la palabra. Reintenta en línea si falta el idioma sin conexión. */
class AndroidSpeech(private val ctx: Context) : SpeechInput {
    private var recognizer: SpeechRecognizer? = null

    override fun listen(onText: (String?) -> Unit, onError: (String) -> Unit) = onMain { begin(true, onText, onError) }

    private fun begin(offline: Boolean, onText: (String?) -> Unit, onError: (String) -> Unit) {
        recognizer?.destroy()
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { onError("Este teléfono no tiene reconocimiento de voz."); return }
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onError(error: Int) {
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> onText(null)
                    12, 13 -> if (offline) begin(false, onText, onError) else onError("No tengo el idioma de voz disponible.")
                    else -> onError("No pude escucharte (código $error).")
                }
            }
            override fun onResults(results: Bundle?) {
                onText(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
            }
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, offline)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        })
    }

    override fun cancel() = onMain { recognizer?.cancel(); recognizer?.destroy(); recognizer = null }
}

class HubAdapter : HubPort {
    override fun ask(text: String, done: (String) -> Unit) {
        HubClient.post("/utterance", JSONObject().put("text", text).toString()) { r ->
            done(if (r.ok) runCatching { JSONObject(r.body).getString("reply") }.getOrDefault(r.body) else HubClient.explain(r))
        }
    }
}

/** Lee el texto en voz alta, partido por frases porque el motor rechaza textos muy largos. */
class TtsSpeaker(ctx: Context) : Speaker {
    private var ready = false
    private var pending: Pair<String, () -> Unit>? = null
    private var finish: (() -> Unit)? = null
    private val tts: TextToSpeech = TextToSpeech(ctx) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            onMain {
                pending?.let { (t, d) -> say(t, d) }
                pending = null
            }
        }
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { if (utteranceId == "car-last") onMain { finish?.invoke() } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { onMain { finish?.invoke() } }
        })
    }

    override fun say(text: String, done: () -> Unit) {
        if (!ready) { pending = text to done; return }
        tts.language = Locale("es", "MX")
        finish = done
        val limit = (TextToSpeech.getMaxSpeechInputLength() - 200).coerceAtLeast(500)
        val parts = mutableListOf<String>()
        var cur = StringBuilder()
        for (sentence in text.split(Regex("(?<=[.!?\\n])\\s+"))) {
            if (cur.length + sentence.length > limit && cur.isNotEmpty()) { parts.add(cur.toString()); cur = StringBuilder() }
            cur.append(sentence).append(' ')
            while (cur.length > limit) { parts.add(cur.substring(0, limit)); cur = StringBuilder(cur.substring(limit)) }
        }
        if (cur.isNotBlank()) parts.add(cur.toString())
        if (parts.isEmpty()) { done(); return }
        parts.forEachIndexed { i, part ->
            val id = if (i == parts.lastIndex) "car-last" else "car-$i"
            tts.speak(part, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
        }
    }

    override fun stop() { finish = null; pending = null; tts.stop() }
    fun shutdown() { tts.shutdown() }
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
