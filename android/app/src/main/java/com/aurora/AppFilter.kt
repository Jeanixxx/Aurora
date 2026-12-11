package com.aurora

/** De qué apps NO lee Aurora, y en qué orden se muestran. Sin Android para poder probarlo en la JVM. */
object AppFilter {
    /** [read]: las que la persona dejó marcadas de entre [shown]. Lo que no se mostró conserva su estado. */
    fun muted(before: Set<String>, shown: List<String>, read: Set<String>): Set<String> =
        before - shown.toSet() + shown.filter { it !in read }

    /** (paquete, nombre) ordenadas por el nombre que ve la persona. */
    fun sorted(apps: List<Pair<String, String>>): List<Pair<String, String>> = apps.sortedBy { it.second.lowercase() }
}
