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

    private var step = Step.WAITING
    private var waited = 0      // antes de empezar: cuánto llevo esperando
    private var run = 0         // voz seguida antes de contar como «empezaste» (un golpe o un clic no es voz)
    private var spoken = 0      // desde la primera voz de verdad
    private var silence = 0     // silencio seguido después de empezar

    /** Lo que pasó al recibir otra ventana de [ms] milisegundos. Después de ENDED o NOTHING ya no cambia. */
    fun feed(speech: Boolean, ms: Int): Step {
        when (step) {
            Step.ENDED, Step.NOTHING -> return step
            Step.WAITING -> {
                waited += ms
                run = if (speech) run + ms else 0
                if (run >= minSpeechMs) { step = Step.SPEAKING; spoken = run; silence = 0 }
                else if (waited >= startTimeoutMs) step = Step.NOTHING
            }
            Step.SPEAKING -> {
                spoken += ms
                silence = if (speech) 0 else silence + ms
                if (silence >= endSilenceMs || spoken >= maxSpeechMs) step = Step.ENDED
            }
        }
        return step
    }

    /** Cuánto llevas hablando (ms), desde la primera voz y sin el silencio del final. */
    val spokenMs: Int get() = spoken - silence
}
