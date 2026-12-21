package com.aurora

import org.json.JSONObject

/**
 * Cosas apuntadas dos veces (0.26, con el hub 0.27): un pendiente y un recordatorio que parecen lo mismo. El hub los encuentra;
 * aquí se enseñan en pares para que la persona elija con cuál quedarse. Nada se borra solo.
 */
data class DupSide(val kind: String, val id: Int, val text: String, val said: String)
data class DupPair(val key: String, val a: DupSide, val b: DupSide)

object Duplicates {
    /** /duplicates del hub. Un hub anterior (404 o cuerpo raro) da lista vacía. */
    fun parse(body: String?): List<DupPair> {
        val pairs = body?.let { runCatching { JSONObject(it).optJSONArray("pairs") }.getOrNull() } ?: return emptyList()
        return (0 until pairs.length()).mapNotNull { n ->
            val p = pairs.optJSONObject(n) ?: return@mapNotNull null
            fun side(k: String, said: String): DupSide? {
                val o = p.optJSONObject(k) ?: return null
                val kind = o.optString("kind").takeIf { it == "task" || it == "reminder" } ?: return null
                if (!o.has("id")) return null
                val text = o.optString("text")
                return DupSide(kind, o.optInt("id"), text, p.optString(said).ifBlank { text })
            }
            val key = p.optString("key").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            DupPair(key, side("a", "a_said") ?: return@mapNotNull null, side("b", "b_said") ?: return@mapNotNull null)
        }
    }

    /** El cuerpo de /duplicates/resolve: quedarse con [keep] o, sin él, decir que son distintos. */
    fun resolve(pair: DupPair, keep: DupSide?): String {
        val o = JSONObject().put("key", pair.key)
        if (keep == null) o.put("distinct", true) else o.put("keep", JSONObject().put("kind", keep.kind).put("id", keep.id))
        return o.toString()
    }
}

/** El historial de una cosa (0.26, con el hub 0.27), como líneas para leer: «22 dic 09:14 · movido a … · por voz». */
object History {
    private val FROM = mapOf("voz" to "por voz", "pantalla" to "en la pantalla", "sin_conexion" to "sin conexión", "duet" to "desde Duet",
                             "programa" to "solo")

    fun lines(body: String?): List<String> {
        val items = body?.let { runCatching { JSONObject(it).optJSONArray("items") }.getOrNull() } ?: return emptyList()
        return (0 until items.length()).mapNotNull { n ->
            val o = items.optJSONObject(n) ?: return@mapNotNull null
            val at = o.optString("at")
            val day = if (at.length >= 10) runCatching { Agenda.shortDate(at.take(10)) }.getOrDefault(at.take(10)) else ""
            val time = if (at.length >= 16) at.substring(11, 16) else ""
            val from = FROM[o.optString("origin")] ?: o.optString("origin")
            listOf("$day $time".trim(), o.optString("what"), from).filter { it.isNotBlank() }.joinToString(" · ")
        }.reversed()   // lo más nuevo arriba
    }
}

/**
 * ¿Nombran lo mismo? La misma regla que el hub (similar.py): palabras sin acentos ni relleno; casi todas las de la frase corta
 * están en la larga. Para avisar antes de crear una copia desde la pantalla.
 */
object Similar {
    private val RELLENO = ("a al ante con de del el en la las lo los mi mis su sus tu tus un una unos unas y o que por para le les me te se ya " +
        "hoy manana pasado recordar recuerdame recordatorio pendiente tengo hay ir es").split(" ").toSet()
    private val ENDS = listOf("selo", "sela", "rle", "rles", "rlo", "rla", "rse")

    fun words(text: String): Set<String> {
        val plain = java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        return Regex("[a-z0-9]+").findAll(plain).map { it.value }.filter { it !in RELLENO && it.length > 1 }.map(::root).toSet()
    }

    private fun root(word: String): String {
        var w = word
        for (end in ENDS) if (w.endsWith(end) && w.length - end.length >= 3) { w = w.dropLast(end.length) + "r"; break }
        return if (w.length > 4 && w.endsWith("s")) w.dropLast(1) else w
    }

    fun same(a: String, b: String): Boolean {
        val x = words(a); val y = words(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        val (small, big) = if (x.size <= y.size) x to y else y to x
        val shared = small.count { it in big }
        return shared >= 2 && shared.toFloat() / small.size >= 0.75f && shared.toFloat() / big.size >= 0.5f
    }
}
