package com.aurora

/** Cómo se ve una respuesta que llega en vivo, frase por frase. Sin Android (se prueba en la JVM). */
object LiveText {
    /** [text]: lo que va del mensaje, una línea corta por renglón; desde [newestStart] está la frase recién llegada. */
    class Shown(val text: String, val newestStart: Int)

    fun render(sentences: List<String>): Shown {
        val said = sentences.dropLast(1).joinToString(" ").trim()
        val newest = sentences.lastOrNull().orEmpty().trim()
        val before = LyricsText.lines(said).joinToString("\n")
        val after = LyricsText.lines(newest).joinToString("\n")
        if (before.isEmpty()) return Shown(after, 0)
        if (after.isEmpty()) return Shown(before, before.length)
        return Shown(before + "\n" + after, before.length + 1)
    }
}
