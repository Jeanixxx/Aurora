package com.aurora

import android.content.Context

/**
 * 0.28: el oído propio de Aurora, sin internet: graba del micrófono a 16 kHz, Silero VAD decide cuándo empezaste y cuándo
 * terminaste ([UtteranceGate]) y Whisper entiende la frase completa ([WhisperText] la limpia). Entrega lo mismo que
 * AuroraEars (nivel de voz, «Entendiendo…» y el texto), así que la pantalla y el modo coche no cambian.
 */
class OwnEar(private val ctx: Context) {
    /** Empieza a escuchar. */
    fun listen(c: AuroraEars.Callbacks) { TODO() }

    /** Termina de escuchar y entiende lo dicho hasta ahora. */
    fun stop() { TODO() }

    /** Aborta sin entregar nada. */
    fun cancel() { TODO() }

    companion object {
        /** Libera la memoria de Whisper (unos 300 MB) cuando no se usa. */
        fun release() { TODO() }
    }
}
