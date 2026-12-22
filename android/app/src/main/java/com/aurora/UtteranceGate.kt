package com.aurora

/**
 * 0.28: cuándo terminaste de hablar, para el oído propio. Recibe, ventana por ventana (32 ms), si Silero VAD oye voz, y
 * decide: sigo esperando, ya empezaste, terminaste (hay que entender lo dicho) o no dijiste nada. Sin Android: se prueba
 * en la JVM con secuencias inventadas.
 *
 * [endSilenceMs]: el silencio que cuenta como «terminé» (1.2 s deja pensar a media frase sin cortarte).
 */
class UtteranceGate(
    val startTimeoutMs: Int = 7000,
    val endSilenceMs: Int = 1200,
    val maxSpeechMs: Int = 25000,
    val minSpeechMs: Int = 200,
) {
    enum class Step { WAITING, SPEAKING, ENDED, NOTHING }

    /** Lo que pasó al recibir otra ventana de [ms] milisegundos. Después de ENDED o NOTHING ya no cambia. */
    fun feed(speech: Boolean, ms: Int): Step = TODO()

    /** Cuánto llevas hablando (ms), desde la primera voz. */
    val spokenMs: Int get() = TODO()
}
