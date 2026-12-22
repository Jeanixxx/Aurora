package com.aurora

/**
 * 0.28: qué oído usa Aurora para una frase. Sin Android: se prueba en la JVM.
 *
 * - Google en línea: el más preciso cuando hay internet (el de siempre).
 * - Google sin conexión: el reconocimiento que trae el teléfono; en español falla más.
 * - El propio: Silero VAD (sabe cuándo terminaste de hablar) + Whisper (entiende español), los dos dentro del teléfono con
 *   sherpa-onnx. Se descarga una vez. Por ahora es el oído sin internet; si en el Motorola entiende mejor que Google, se
 *   puede dejar siempre con «Siempre el propio».
 */
enum class EarMode { AUTO, OWN, GOOGLE }

enum class Ear { GOOGLE_ONLINE, GOOGLE_OFFLINE, OWN }

object EarRoute {
    /** El oído con el que empieza a escuchar. */
    fun first(mode: EarMode, online: Boolean, ownReady: Boolean): Ear {
        val google = if (online) Ear.GOOGLE_ONLINE else Ear.GOOGLE_OFFLINE
        return when (mode) {
            EarMode.GOOGLE -> google
            EarMode.OWN -> if (ownReady) Ear.OWN else google
            EarMode.AUTO -> if (!online && ownReady) Ear.OWN else google
        }
    }

    /**
     * Google falló por red o porque falta el idioma sin conexión: a qué oído pasar (null: a ninguno, se avisa del error).
     * [triedOther]: ya se probó el otro modo de Google.
     */
    fun afterGoogleFailed(mode: EarMode, online: Boolean, ownReady: Boolean, triedOther: Boolean): Ear? = when {
        mode != EarMode.GOOGLE && ownReady -> Ear.OWN
        triedOther -> null
        else -> if (online) Ear.GOOGLE_OFFLINE else Ear.GOOGLE_ONLINE
    }

    /** El nombre en el panel. */
    fun label(mode: EarMode): String = when (mode) {
        EarMode.AUTO -> "Automático: Google con internet, el propio sin internet"
        EarMode.OWN -> "Siempre el propio (sin internet)"
        EarMode.GOOGLE -> "Siempre Google"
    }

    /** El siguiente al tocar la fila del panel. */
    fun next(mode: EarMode): EarMode = EarMode.values()[(mode.ordinal + 1) % EarMode.values().size]

    /** Lo guardado en las preferencias (texto) a un modo; lo desconocido es Automático. */
    fun parse(saved: String?): EarMode = EarMode.values().firstOrNull { it.name == saved } ?: EarMode.AUTO
}
