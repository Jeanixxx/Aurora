package com.aurora

import android.content.Context
import java.io.File

/**
 * 0.28: los modelos del oído propio. Se descargan una vez (unos 160 MB, mejor con Wi-Fi) y quedan en el teléfono:
 * Silero VAD (detecta voz y silencio, 0.6 MB, de los modelos publicados por sherpa-onnx) y Whisper base en español
 * (codificador y decodificador cuantizados + tokens, de la cuenta de Hugging Face de sherpa-onnx). Licencias: MIT los dos.
 * Como VoskModel: todo se baja aparte y solo al final ocupa su lugar (AtomicWrite); a medias nunca cuenta como listo.
 */
object OwnEarModel {
    /** Avance de la descarga 0..100, -1 si no hay descarga en curso, -2 si falló. */
    @Volatile var progress = -1
        private set
    @Volatile var lastError = ""
        private set
    val downloading get() = progress in 0..99

    fun dir(ctx: Context): File = TODO()
    fun ready(ctx: Context): Boolean = TODO()
    fun vad(ctx: Context): File = TODO()
    fun encoder(ctx: Context): File = TODO()
    fun decoder(ctx: Context): File = TODO()
    fun tokens(ctx: Context): File = TODO()
    fun download(ctx: Context, done: (Boolean) -> Unit = {}) { TODO() }
}
