package com.aurora

/** Lo que importa de una voz del sistema; separado de la clase de Android para poder probar la elección en la JVM. */
data class VoiceInfo(val name: String, val lang: String, val quality: Int, val needsNetwork: Boolean)

/** Elige la mejor voz en español: región más cercana a México, luego mayor calidad, luego la que no necesita red. */
object VoicePick {
    private val order = listOf("es-MX", "es-US", "es-419", "es-ES")

    private fun norm(lang: String) = lang.replace('_', '-')
    private fun isSpanish(v: VoiceInfo) = norm(v.lang).startsWith("es", ignoreCase = true)
    private fun region(v: VoiceInfo): Int {
        val i = order.indexOfFirst { it.equals(norm(v.lang), ignoreCase = true) }
        return if (i >= 0) i else order.size
    }

    fun ranked(voices: List<VoiceInfo>): List<VoiceInfo> =
        voices.filter { isSpanish(it) }
            .sortedWith(compareBy<VoiceInfo> { region(it) }.thenByDescending { it.quality }.thenBy { it.needsNetwork }.thenBy { it.name })

    fun best(voices: List<VoiceInfo>): VoiceInfo? = ranked(voices).firstOrNull()
}

/** Qué decir de la voz según lo que el motor de voz reporta. Separado para poder probarlo sin Android. */
object VoiceStatus {
    enum class Kind { PREPARING, LISTED, SYSTEM_SPANISH, MISSING }

    /** [listed]: voces en español instaladas; [spanishWorks]: el motor dice que sabe hablar español aunque no las liste. */
    fun kind(engineReady: Boolean, listed: Int, spanishWorks: Boolean): Kind = when {
        listed > 0 -> Kind.LISTED
        !engineReady -> Kind.PREPARING
        spanishWorks -> Kind.SYSTEM_SPANISH
        else -> Kind.MISSING
    }
}
