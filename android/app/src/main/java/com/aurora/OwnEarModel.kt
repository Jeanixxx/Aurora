package com.aurora

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 0.29: los modelos del oído propio. Se descargan una vez (unos 160 MB, mejor con Wi-Fi) y quedan en el teléfono:
 * Silero VAD (detecta voz y silencio, 0.6 MB, de los modelos publicados por sherpa-onnx) y Whisper base en español
 * (codificador y decodificador cuantizados + tokens, de la cuenta de Hugging Face de sherpa-onnx). Licencias: MIT los dos.
 * Como VoskModel: todo se baja aparte y solo al final ocupa su lugar (AtomicWrite); a medias nunca cuenta como listo.
 */
object OwnEarModel {
    private class Part(val name: String, val url: String, val minBytes: Long, val sha256: String? = null)

    private const val HF = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base/resolve/main"
    private val PARTS = listOf(
        // la huella del VAD se sacó del archivo publicado (22 dic 2026); los de Whisper se revisan por tamaño y porque
        // sherpa-onnx los carga (un archivo cortado o cambiado no abre)
        Part("silero_vad.onnx", "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx", 600_000,
             "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6"),
        Part("base-encoder.int8.onnx", "$HF/base-encoder.int8.onnx", 25_000_000),
        Part("base-decoder.int8.onnx", "$HF/base-decoder.int8.onnx", 120_000_000),
        Part("base-tokens.txt", "$HF/base-tokens.txt", 500_000),
    )
    private val TOTAL = PARTS.sumOf { it.minBytes }

    /** Avance de la descarga 0..100, -1 si no hay descarga en curso, -2 si falló. */
    @Volatile var progress = -1
        private set
    @Volatile var lastError = ""
        private set
    val downloading get() = progress in 0..99

    fun dir(ctx: Context): File = File(ctx.filesDir, "oido-whisper")
    fun ready(ctx: Context): Boolean = PARTS.all { File(dir(ctx), it.name).length() >= it.minBytes }
    fun vad(ctx: Context): File = File(dir(ctx), "silero_vad.onnx")
    fun encoder(ctx: Context): File = File(dir(ctx), "base-encoder.int8.onnx")
    fun decoder(ctx: Context): File = File(dir(ctx), "base-decoder.int8.onnx")
    fun tokens(ctx: Context): File = File(dir(ctx), "base-tokens.txt")

    fun download(ctx: Context, done: (Boolean) -> Unit = {}) {
        if (downloading) return
        progress = 0
        lastError = ""
        Thread {
            try {
                var before = 0L
                AtomicWrite.dir(dir(ctx), { part ->
                    for (p in PARTS) {
                        val out = File(part, p.name)
                        fetch(p, out) { got -> progress = ((before + got) * 99 / TOTAL).toInt().coerceIn(0, 98) }
                        if (out.length() < p.minBytes) throw IllegalStateException("${p.name} llegó incompleto")
                        if (p.sha256 != null && sha256(out) != p.sha256) throw IllegalStateException("${p.name} no es el esperado")
                        before += p.minBytes
                    }
                }, { part -> PARTS.all { File(part, it.name).length() >= it.minBytes } })
                progress = 100
                done(true)
            } catch (e: Exception) {
                lastError = "No pude descargar el oído sin internet: ${e.message}"
                progress = -2
                done(false)
            }
        }.start()
    }

    private fun fetch(p: Part, out: File, onBytes: (Long) -> Unit) {
        var url = URL(p.url)
        // GitHub y Hugging Face mandan la descarga a otro servidor: se siguen hasta 5 saltos, solo por https
        repeat(5) {
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000
            c.readTimeout = 30000
            val code = c.responseCode
            if (code in 300..399) {
                val next = URL(url, c.getHeaderField("Location") ?: throw IllegalStateException("${p.name}: redirección sin destino"))
                c.disconnect()
                if (next.protocol != "https") throw IllegalStateException("${p.name}: redirección sin https")
                url = next
                return@repeat
            }
            if (code !in 200..299) throw IllegalStateException("${p.name}: el servidor respondió $code")
            c.inputStream.use { i ->
                out.outputStream().use { o ->
                    val buf = ByteArray(256 * 1024)
                    var read = 0L
                    while (true) {
                        val n = i.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        read += n
                        onBytes(read)
                    }
                }
            }
            return
        }
        throw IllegalStateException("${p.name}: demasiadas redirecciones")
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
