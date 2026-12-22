package com.aurora

/**
 * 0.28: limpia lo que entiende Whisper antes de mandarlo al hub. Whisper inventa frases cuando oye ruido o silencio
 * («Subtítulos realizados por la comunidad de Amara.org», «¡Gracias por ver!») y marca sonidos entre corchetes
 * («[Música]», «(risas)»). Sin Android: se prueba en la JVM.
 */
object WhisperText {
    /** El texto limpio, o null si no queda nada que valga la pena mandar. */
    fun clean(raw: String?): String? = TODO()
}
