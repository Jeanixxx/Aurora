package com.aurora

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlin.math.sqrt

/**
 * 0.29: el oído propio de Aurora, sin internet: graba del micrófono a 16 kHz, Silero VAD decide cuándo empezaste y cuándo
 * terminaste ([UtteranceGate]) y Whisper entiende la frase completa ([WhisperText] la limpia). Entrega lo mismo que
 * AuroraEars (nivel de voz, «Entendiendo…» y el texto), así que la pantalla y el modo coche no cambian.
 */
class OwnEar(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var gen = 0
    @Volatile private var stopAsked = false

    /** Empieza a escuchar. */
    fun listen(c: AuroraEars.Callbacks, espera: Long = 0) {
        val g = ++gen
        stopAsked = false
        Thread({ run(g, c, espera) }, "oido-propio").start()
    }

    /** Termina de escuchar y entiende lo dicho hasta ahora. */
    fun stop() { stopAsked = true }

    /** Aborta sin entregar nada. */
    fun cancel() { gen++ }

    private fun post(g: Int, block: () -> Unit) { main.post { if (g == gen) block() } }

    @SuppressLint("MissingPermission")   // quien llama ya revisó el permiso del micrófono
    private fun run(g: Int, c: AuroraEars.Callbacks, espera: Long) {
        val rec: AudioRecord
        val vad: Vad
        try {
            vad = Vad(null, VadModelConfig().apply {
                sileroVadModelConfig = SileroVadModelConfig().apply {
                    model = OwnEarModel.vad(ctx).absolutePath
                    threshold = 0.5f
                    windowSize = WINDOW
                }
                sampleRate = RATE
                numThreads = 1
            })
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                              AudioFormat.ENCODING_PCM_16BIT, maxOf(min, WINDOW * 8))
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                vad.release()
                post(g) { c.onError(3, AuroraEars.describe(3)) }
                return
            }
        } catch (e: Throwable) {
            post(g) { c.onError(-2, "El oído sin internet no arrancó: ${e.message}") }
            return
        }
        // Whisper tarda en cargar (1 o 2 s la primera vez): se carga mientras ya estás hablando
        val loader = Thread({ runCatching { recognizer(ctx) } }, "oido-propio-carga").apply { start() }
        val gate = if (espera > 0) UtteranceGate(startTimeoutMs = espera.toInt()) else UtteranceGate()
        val pre = ArrayDeque<FloatArray>()   // lo de antes de que empezaras (~300 ms), para no comerse la primera sílaba
        val said = ArrayList<FloatArray>()
        val frame = ShortArray(WINDOW)
        var step = UtteranceGate.Step.WAITING
        try {
            rec.startRecording()
            while (g == gen) {
                var n = 0
                while (n < WINDOW) { val r = rec.read(frame, n, WINDOW - n); if (r <= 0) break; n += r }
                if (n < WINDOW) break
                val f = FloatArray(WINDOW) { frame[it] / 32768f }
                vad.acceptWaveform(f)
                while (!vad.empty()) vad.pop()   // los trozos del VAD no se usan: quien decide el final es UtteranceGate
                val level = (rms(f) * 9f).coerceIn(0f, 1f)
                post(g) { c.onLevel(level) }
                val before = step
                step = gate.feed(vad.isSpeechDetected(), WINDOW * 1000 / RATE)
                if (step == UtteranceGate.Step.WAITING) {
                    pre.addLast(f)
                    if (pre.size > PRE_ROLL) pre.removeFirst()
                } else {
                    if (before == UtteranceGate.Step.WAITING) { said.addAll(pre); pre.clear() }
                    said.add(f)
                }
                if (stopAsked) step = if (step == UtteranceGate.Step.WAITING) UtteranceGate.Step.NOTHING else UtteranceGate.Step.ENDED
                if (step == UtteranceGate.Step.ENDED || step == UtteranceGate.Step.NOTHING) break
            }
        } catch (e: Throwable) {
            post(g) { c.onError(3, AuroraEars.describe(3)) }
            return
        } finally {
            runCatching { rec.stop() }
            rec.release()
            vad.release()
        }
        if (g != gen) return
        post(g) { c.onLevel(0f) }
        if (step != UtteranceGate.Step.ENDED || said.isEmpty()) {
            post(g) { c.onText(null) }
            return
        }
        post(g) { c.onPartial("Entendiendo…") }
        loader.join()
        val text = try {
            val r = recognizer(ctx)
            val all = FloatArray(said.sumOf { it.size })
            var at = 0
            for (part in said) { part.copyInto(all, at); at += part.size }
            synchronized(Companion) {
                val s = r.createStream()
                try {
                    s.acceptWaveform(all, RATE)
                    r.decode(s)
                    r.getResult(s).text
                } finally {
                    s.release()
                }
            }
        } catch (e: Throwable) {
            post(g) { c.onError(-2, "El oído sin internet no pudo entender: ${e.message}") }
            return
        }
        post(g) { c.onText(WhisperText.clean(text)) }
    }

    private fun rms(f: FloatArray): Float {
        var s = 0f
        for (v in f) s += v * v
        return sqrt(s / f.size)
    }

    companion object {
        private const val RATE = 16000
        private const val WINDOW = 512          // 32 ms: la ventana que pide Silero VAD
        private const val PRE_ROLL = 10         // ~300 ms antes de la primera voz
        private var loaded: OfflineRecognizer? = null

        @Synchronized private fun recognizer(ctx: Context): OfflineRecognizer {
            loaded?.let { return it }
            val wh = OfflineWhisperModelConfig().apply {
                encoder = OwnEarModel.encoder(ctx).absolutePath
                decoder = OwnEarModel.decoder(ctx).absolutePath
                language = "es"
                task = "transcribe"
            }
            val model = OfflineModelConfig().apply {
                whisper = wh
                tokens = OwnEarModel.tokens(ctx).absolutePath
                numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                modelType = "whisper"
            }
            val config = OfflineRecognizerConfig().apply {
                modelConfig = model
                decodingMethod = "greedy_search"
            }
            return OfflineRecognizer(null, config).also { loaded = it }
        }

        /** Libera la memoria de Whisper (unos 300 MB) cuando no se usa. */
        @Synchronized fun release() {
            loaded?.release()
            loaded = null
        }
    }
}
