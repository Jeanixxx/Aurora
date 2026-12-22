package com.aurora

/**
 * 0.28: limpia lo que entiende Whisper antes de mandarlo al hub. Whisper inventa frases cuando oye ruido o silencio
 * («Subtítulos realizados por la comunidad de Amara.org», «¡Gracias por ver!») y marca sonidos entre corchetes
 * («[Música]», «(risas)»). Sin Android: se prueba en la JVM.
 */
object WhisperText {
    /** El texto limpio, o null si no queda nada que valga la pena mandar. */
    fun clean(raw: String?): String? {
        var t = raw ?: return null
        t = TAGS.replace(t, " ")
        for (h in HALLUCINATIONS) t = Regex(Regex.escape(h), RegexOption.IGNORE_CASE).replace(t, " ")
        t = t.replace(Regex("""\s+"""), " ").trim()
        return t.takeIf { s -> s.any { it.isLetterOrDigit() } }
    }

    // [Música], (risas), *aplausos*, ♪
    private val TAGS = Regex("""\[[^\]]*]|\([^)]*\)|\*[^*]*\*|[♪♫]""")
    // frases que Whisper inventa con ruido o silencio (las de su entrenamiento con subtítulos)
    private val HALLUCINATIONS = listOf(
        "Subtítulos realizados por la comunidad de Amara.org",
        "Subtítulos por la comunidad de Amara.org",
        "Subtitulado por la comunidad de Amara.org",
        "¡Gracias por ver!", "Gracias por ver.", "Gracias por ver el video.", "¡Suscríbete!", "Suscríbete al canal.",
    )
}
