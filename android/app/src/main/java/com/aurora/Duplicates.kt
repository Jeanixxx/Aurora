package com.aurora

/**
 * Cosas apuntadas dos veces (0.26, con el hub 0.27): un pendiente y un recordatorio que parecen lo mismo. El hub los encuentra;
 * aquí se enseñan en pares para que la persona elija con cuál quedarse. Nada se borra solo.
 */
data class DupSide(val kind: String, val id: Int, val text: String, val said: String)
data class DupPair(val key: String, val a: DupSide, val b: DupSide)

object Duplicates {
    /** /duplicates del hub. Un hub anterior (404 o cuerpo raro) da lista vacía. */
    fun parse(body: String?): List<DupPair> = TODO()

    /** El cuerpo de /duplicates/resolve: quedarse con [keep] o decir que son distintos. */
    fun resolve(pair: DupPair, keep: DupSide?): String = TODO()
}
