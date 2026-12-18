package com.aurora

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * El único oído de Aurora. La pantalla y el modo coche escuchan por aquí.
 * Con internet usa el reconocimiento de Google en línea (el más preciso, gratis); sin internet, el que
 * va dentro del teléfono. Si uno falla por idioma o red, prueba el otro y reintenta una vez los fallos pasajeros.
 */
class AuroraEars(private val ctx: Context) {
    interface Callbacks {
        fun onLevel(v: Float)
        fun onPartial(t: String)
        /** Texto entendido, o null si no se oyó nada. */
        fun onText(t: String?)
        /** Fallo definitivo, con el código de Android (-1 = sin reconocimiento disponible). */
        fun onError(code: Int, message: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null
    private var cb: Callbacks? = null
    private var gen = 0

    init { Vocabulary.words(ctx) }   // se va leyendo desde ya para que la primera frase lo tenga

    private fun onMain(block: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) }

    fun listen(c: Callbacks) = onMain {
        cb = c
        gen++
        begin(online = hasNetwork(), attempt = 0, triedOther = false, g = gen)
    }

    /** Termina de escuchar y entrega lo entendido hasta ahora. */
    fun stop() = onMain { rec?.stopListening() }

    /** Aborta sin entregar nada (el micrófono se libera). */
    fun cancel() = onMain {
        gen++
        rec?.cancel()
        rec?.destroy()
        rec = null
    }

    private fun hasNetwork(): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun begin(online: Boolean, attempt: Int, triedOther: Boolean, g: Int) {
        val c = cb ?: return
        rec?.destroy()
        rec = null
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { c.onError(-1, describe(-1)); return }
        // si Aurora es el asistente del teléfono, el reconocedor del sistema es ella misma: se usa directo el de Google
        val r = Recognizers.other(ctx)?.takeIf { Recognizers.systemIsAurora(ctx) }
            ?.let { SpeechRecognizer.createSpeechRecognizer(ctx, it) } ?: SpeechRecognizer.createSpeechRecognizer(ctx)
        rec = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) { if (g == gen) c.onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { if (g == gen) c.onLevel(0f) }
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle?) {
                val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (g == gen && !t.isNullOrBlank()) c.onPartial(t)
            }

            override fun onError(error: Int) {
                if (g != gen) return
                val languageMissing = error == 12 || error == 13
                val networkFailure = error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                val transient = error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    error == SpeechRecognizer.ERROR_SERVER || error == 11 /* SERVER_DISCONNECTED */
                when {
                    error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> c.onText(null)
                    (languageMissing || networkFailure) && !triedOther -> begin(!online, attempt, true, g) // probar el otro modo
                    transient && attempt < 1 -> main.postDelayed({ if (g == gen) begin(online, attempt + 1, triedOther, g) }, 350)
                    else -> c.onError(error, describe(error))
                }
            }

            override fun onResults(results: Bundle?) {
                if (g == gen) c.onText(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
            }
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, !online)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // No cortar a media frase cuando haces una pausa para pensar
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
            if (Build.VERSION.SDK_INT >= 33) putExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(Vocabulary.words(ctx)))
        })
    }

    companion object {
        fun describe(error: Int): String = when (error) {
            -1 -> "Este teléfono no tiene reconocimiento de voz."
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No te escuché. Inténtalo de nuevo."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Falta el permiso del micrófono. Dalo desde Conexiones."
            SpeechRecognizer.ERROR_AUDIO -> "No pude usar el micrófono. Puede que otra app lo esté usando (código $error)."
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                "No hay internet para reconocer tu voz y falta el idioma sin conexión (código $error)."
            12, 13 -> "Falta el idioma español para reconocer sin internet (código $error)."
            else -> "El reconocimiento de voz falló (código $error)."
        }

        /** Fallos tras los que conviene abrir la pantalla de voz de Google, que funciona aunque el reconocedor integrado no. */
        fun worthDialog(code: Int) = code == -1 || code == 4 || code == 5 || code == 8 || code == 11
    }
}
