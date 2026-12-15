package com.aurora

/** La respuesta de Aurora como letra de canción: una línea corta tras otra, cada una con su tiempo. Sin Android. */
object LyricsText {
    private const val MAX = 64
    private val sentenceEnd = Regex("(?<=[.!?…])\\s+")

    // «p. m.», «Dr.», «Sra.», «1.»: el punto no termina la frase
    private val abbreviation = Regex("(?i)(?:^|\\s)(?:[a-záéíóúñ]|\\d{1,3}|dr|dra|sr|sra|srta|lic|ing|arq|mtro|mtra|prof|no|núm|tel|av|col|aprox|ej|pág|vs|etc)\\.$")

    fun lines(text: String): List<String> = text.split('\n')
        .flatMap { joinAbbreviations(it.trim().split(sentenceEnd)) }
        .map { it.trim() }.filter { it.isNotEmpty() }
        .flatMap { breakLong(it) }

    private fun joinAbbreviations(parts: List<String>): List<String> {
        val out = mutableListOf<String>()
        parts.forEach { p -> if (out.isNotEmpty() && abbreviation.containsMatchIn(out.last())) out[out.size - 1] = out.last() + " " + p else out.add(p) }
        return out
    }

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

    /** Cuánto dura cada línea: al ritmo de la voz (unos 15 caracteres por segundo) o, si solo se lee, mucho más rápido. */
    fun millis(line: String, reading: Boolean = false): Long =
        if (reading) (line.length * 22L).coerceIn(280L, 1400L) else (line.length * 66L).coerceIn(800L, 4200L)
}
