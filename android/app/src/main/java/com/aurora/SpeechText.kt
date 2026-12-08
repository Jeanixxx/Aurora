package com.aurora

/** Prepara texto para leerlo en voz alta: sin markdown, enlaces ni emojis, y partido en trozos que el motor acepta. */
object SpeechText {
    private val link = Regex("""\[([^\]]+)]\([^)]*\)""")
    private val url = Regex("""https?://\S+""")
    private val bullet = Regex("""(?m)^\s*(?:[-*•]|\d+[.)])\s+""")
    private val heading = Regex("""(?m)^\s*#{1,6}\s*""")
    private val marks = Regex("""[*_`~>|]+""")
    private val spaces = Regex("""[ \t]+""")
    private val blankLines = Regex("""\n{2,}""")
    private val sentenceEnd = Regex("""(?<=[.!?…])\s+|\n+""")

    fun clean(s: String): String {
        var t = s
        t = link.replace(t) { it.groupValues[1] }
        t = url.replace(t, "")
        t = heading.replace(t, "")
        t = bullet.replace(t, "")
        t = marks.replace(t, "")
        t = stripEmoji(t)
        t = spaces.replace(t, " ")
        t = blankLines.replace(t, "\n")
        return t.trim()
    }

    private fun stripEmoji(t: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < t.length) {
            val cp = t.codePointAt(i)
            i += Character.charCount(cp)
            val type = Character.getType(cp)
            val emoji = cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp == 0xFE0F || cp == 0x200D || type == Character.SURROGATE.toInt()
            if (!emoji) sb.appendCodePoint(cp)
        }
        return sb.toString()
    }

    /** Frases agrupadas en trozos de a lo sumo [limit] caracteres; una frase más larga se corta por palabras. */
    fun chunks(s: String, limit: Int): List<String> {
        val out = mutableListOf<String>()
        var cur = StringBuilder()
        fun flush() { if (cur.isNotBlank()) out.add(cur.toString().trim()); cur = StringBuilder() }
        for (sentence in s.split(sentenceEnd).map { it.trim() }.filter { it.isNotEmpty() }) {
            var rest = sentence
            while (rest.length > limit) {
                flush()
                val cut = rest.lastIndexOf(' ', limit).takeIf { it > 0 } ?: limit
                out.add(rest.substring(0, cut).trim())
                rest = rest.substring(cut).trim()
            }
            if (cur.length + rest.length + 1 > limit) flush()
            if (rest.isNotEmpty()) cur.append(rest).append(' ')
        }
        flush()
        return out
    }
}
