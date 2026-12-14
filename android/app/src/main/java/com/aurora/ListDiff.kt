package com.aurora

/** Qué cambió entre dos versiones de una lista, para animar lo que se agregó y lo que se quitó. Sin Android. */
object ListDiff {
    /** [added]: claves nuevas; [removed]: (lugar que tenían antes, clave). */
    data class Change(val added: Set<String>, val removed: List<Pair<Int, String>>)

    fun compare(old: List<String>, new: List<String>): Change {
        val before = old.toSet()
        val after = new.toSet()
        return Change(
            added = new.filter { it !in before }.toSet(),
            removed = old.withIndex().filter { it.value !in after }.map { it.index to it.value },
        )
    }
}
