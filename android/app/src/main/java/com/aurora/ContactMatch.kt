package com.aurora

import java.text.Normalizer

/** Busca a quién llamar entre los nombres de los contactos. Sin Android para poder probarlo en la JVM. */
object ContactMatch {
    sealed class Result {
        data class One(val name: String) : Result()
        data class Many(val names: List<String>) : Result()
        object None : Result()
    }

    private fun norm(s: String) =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().trim()

    fun isNumber(q: String) = q.count { it.isDigit() } >= 3 && q.all { it.isDigit() || it in "+ -()" }

    /** ¿Es el mismo nombre, sin contar mayúsculas ni acentos? */
    fun exact(query: String, name: String) = norm(query) == norm(name)

    /** Los que encajan por palabras completas o su inicio: «Ana» no es «Mariana», pero «rosa p» sí es «Rosa Pérez». */
    fun parecidos(query: String, names: List<String>): List<String> {
        val words = norm(query).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return names.filter { n ->
            val nw = norm(n).split(Regex("[^\\p{L}\\p{N}]+"))
            words.all { w -> nw.any { it.startsWith(w) } }
        }
    }

    fun pick(query: String, names: List<String>): Result {
        val q = norm(query)
        if (q.isEmpty()) return Result.None
        val unique = names.distinctBy { norm(it) }
        unique.filter { norm(it) == q }.let { if (it.size == 1) return Result.One(it[0]) }
        val hits = parecidos(query, unique)
        return when (hits.size) {
            0 -> Result.None
            1 -> Result.One(hits[0])
            else -> Result.Many(hits.take(3))
        }
    }
}
