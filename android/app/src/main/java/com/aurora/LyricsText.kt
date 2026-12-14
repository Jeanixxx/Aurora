package com.aurora

/** La respuesta de Aurora como letra de canción: una línea corta tras otra, cada una con su tiempo. Sin Android. */
object LyricsText {
    private const val MAX = 64
    private val sentenceEnd = Regex("(?<=[.!?…])\\s+")

    fun lines(text: String): List<String> = text.split('\n')
        .flatMap { it.trim().split(sentenceEnd) }
        .map { it.trim() }.filter { it.isNotEmpty() }
        .flatMap { breakLong(it) }

    /** Una frase larga se parte en una coma o un espacio, nunca a media palabra. */
    private fun breakLong(line: String): List<String> {
        val out = mutableListOf<String>()
        var rest = line
        while (rest.length > MAX) {
            val comma = maxOf(rest.lastIndexOf(", ", MAX), rest.lastIndexOf("; ", MAX))
            val cut = if (comma > MAX / 2) comma + 1 else rest.lastIndexOf(' ', MAX).takeIf { it > 0 } ?: MAX
            out.add(rest.substring(0, cut).trim())
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out.add(rest)
        return out
    }

    /** Cuánto dura cada línea al decirse o leerse (unos 15 caracteres por segundo). */
    fun millis(line: String): Long = (line.length * 66L).coerceIn(800L, 4200L)
}
