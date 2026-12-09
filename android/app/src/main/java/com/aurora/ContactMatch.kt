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

    fun pick(query: String, names: List<String>): Result {
        val q = norm(query)
        if (q.isEmpty()) return Result.None
        val unique = names.distinctBy { norm(it) }
        unique.filter { norm(it) == q }.let { if (it.size == 1) return Result.One(it[0]) }
        val words = q.split(Regex("\\s+"))
        val hits = unique.filter { n -> val nn = norm(n); words.all { it in nn } }
        return when (hits.size) {
            0 -> Result.None
            1 -> Result.One(hits[0])
            else -> Result.Many(hits.take(3))
        }
    }
}
