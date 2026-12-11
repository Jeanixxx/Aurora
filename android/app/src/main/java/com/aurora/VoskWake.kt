package com.aurora

import android.content.Context
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/** Modelo de voz en español de Vosk (pequeño, ~40 MB). Se descarga una vez desde internet y queda en el teléfono. */
object VoskModel {
    private const val URL_ZIP = "https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip"

    /** Avance de la descarga 0..100, -1 si no hay descarga en curso, -2 si falló. */
    @Volatile var progress = -1
        private set
    @Volatile var lastError = ""
        private set

    fun dir(ctx: Context) = File(ctx.filesDir, "vosk-es")
    fun ready(ctx: Context) = File(dir(ctx), "am/final.mdl").exists()
    val downloading get() = progress in 0..99

    fun download(ctx: Context, done: (Boolean) -> Unit = {}) {
        if (downloading) return
        progress = 0
        lastError = ""
        Thread {
            val target = dir(ctx)
            val tmp = File(ctx.cacheDir, "vosk-es.zip")
            try {
                val c = URL(URL_ZIP).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 30000
                if (c.responseCode !in 200..299) throw IllegalStateException("el servidor respondió ${c.responseCode}")
                val total = c.contentLengthLong
                c.inputStream.use { i ->
                    tmp.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        var read = 0L
                        while (true) {
                            val n = i.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            read += n
                            if (total > 0) progress = (read * 90 / total).toInt().coerceIn(0, 89)
                        }
                    }
                }
                // se extrae aparte y solo al final ocupa su lugar: una extracción cortada nunca cuenta como «lista»
                AtomicWrite.dir(target, { part ->
                    ZipInputStream(tmp.inputStream().buffered()).use { z ->
                        while (true) {
                            val e = z.nextEntry ?: break
                            val rel = SafeZip.relative(e.name) ?: continue
                            val out = File(part, rel)
                            if (e.isDirectory) out.mkdirs() else {
                                out.parentFile?.mkdirs()
                                out.outputStream().use { z.copyTo(it) }
                            }
                        }
                    }
                }, { part -> File(part, "am/final.mdl").exists() })
                tmp.delete()
                progress = 100
                done(true)
            } catch (e: Exception) {
                tmp.delete()
                lastError = "No pude descargar la voz de la palabra: ${e.message}"
                progress = -2
                done(false)
            } finally {
                tmp.delete()
            }
        }.start()
    }
}

/**
 * Detector de "Aurora" sin cuenta ni clave: Vosk con una gramática de una sola palabra. Funciona sin internet.
 * Gasta más batería y se equivoca más que Picovoice; por eso Picovoice, si está configurado, tiene prioridad.
 */
class VoskWake(private val ctx: Context, private val onProblem: (String) -> Unit) : WakeEngine {
    private var service: SpeechService? = null
    private var recognizer: Recognizer? = null
    private var gen = 0

    companion object {
        private var model: Model? = null

        /** Libera la memoria del modelo (al apagar el modo coche). */
        @Synchronized fun release() { model?.close(); model = null }

        @Synchronized private fun model(ctx: Context): Model =
            model ?: Model(VoskModel.dir(ctx).absolutePath).also { model = it }
    }

    @Synchronized override fun start(onWake: () -> Unit) {
        stop()
        val g = ++gen
        Thread {
            try {
                LibVosk.setLogLevel(LogLevel.WARNINGS)
                // con el mismo candado que release(): el modelo no puede cerrarse entre obtenerlo y usarlo
                val rec = synchronized(VoskWake) { Recognizer(model(ctx), 16000f, "[\"aurora\", \"[unk]\"]") }
                val svc = SpeechService(rec, 16000f)
                synchronized(this) {
                    if (g != gen) { svc.shutdown(); rec.close(); return@Thread }
                    recognizer = rec
                    service = svc
                }
                var fired = false
                svc.startListening(object : RecognitionListener {
                    private fun check(json: String) {
                        if (fired || g != gen || !WakeText.heardWake(json)) return
                        fired = true
                        onWake()
                    }
                    override fun onPartialResult(hypothesis: String?) { hypothesis?.let(::check) }
                    override fun onResult(hypothesis: String?) { hypothesis?.let(::check) }
                    override fun onFinalResult(hypothesis: String?) { hypothesis?.let(::check) }
                    override fun onError(exception: Exception?) { if (g == gen) onProblem("El detector falló: ${exception?.message}") }
                    override fun onTimeout() {}
                })
            } catch (e: Exception) {
                if (g == gen) onProblem("No pude iniciar el detector: ${e.message}")
            }
        }.start()
    }

    @Synchronized override fun stop() {
        gen++
        service?.let { runCatching { it.stop() }; runCatching { it.shutdown() } }
        recognizer?.let { runCatching { it.close() } }
        service = null
        recognizer = null
    }
}

/** Elige el detector: Picovoice si el usuario lo configuró (más preciso); si no, Vosk (sin cuenta). */
object WakeEngines {
    fun usingPicovoice(ctx: Context) = CarPrefs.accessKey(ctx).isNotEmpty() && CarPrefs.hasKeyword(ctx)

    fun create(ctx: Context, onProblem: (String) -> Unit): WakeEngine =
        if (usingPicovoice(ctx)) PorcupineWake(ctx, onProblem) else VoskWake(ctx, onProblem)
}
