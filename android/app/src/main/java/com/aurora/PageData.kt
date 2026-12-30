package com.aurora

import org.json.JSONArray
import org.json.JSONObject

/** Una fila de las ventanas (recordatorios, pendientes, notas, lo que sé de ti). [forget]: ruta del hub para olvidarla. */
data class PageItem(val key: String, val text: String, val note: String = "", val forget: String? = null)

/** Lo que el hub contesta, convertido a filas. Un dato con otra forma (hub más nuevo o viejo) se salta en vez de cerrar la app. */
object PageData {
    private fun array(body: String, name: String): JSONArray =
        runCatching { JSONObject(body).optJSONArray(name) }.getOrNull() ?: JSONArray()

    private fun objects(a: JSONArray) = (0 until a.length()).mapNotNull { a.optJSONObject(it) }

    /** «2026-12-14T09:30:00» → «14/12 09:30». */
    fun when_(due: String): String =
        if (due.length >= 16 && due[10] == 'T') "${due.substring(8, 10)}/${due.substring(5, 7)} ${due.substring(11, 16)}" else due

    fun reminders(body: String) = objects(array(body, "items")).filter { it.has("id") && it.has("text") }
        .map { PageItem("r${it.optInt("id")}", it.optString("text"), when_(it.optString("due"))) }

    fun tasks(body: String) = objects(array(body, "items")).filter { it.has("id") && it.has("text") }
        .map { PageItem("t${it.optInt("id")}", it.optString("text")) }

    /** Las más nuevas arriba. */
    fun notes(body: String): List<PageItem> {
        val a = array(body, "items")
        val seen = HashMap<String, Int>()   // dos notas iguales se distinguen por cuántas van, no por su lugar (que cambia al agregar)
        return (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
            .map { t -> PageItem("n${seen.merge(t, 1, Int::plus)}:$t", t) }.reversed()
    }

    fun learned(body: String): List<PageItem> {
        val facts = objects(array(body, "facts")).filter { it.has("id") && it.has("text") }
            .map { PageItem("f${it.optInt("id")}", it.optString("text"), forget = "/learned/facts/${it.optInt("id")}") }
        val habits = objects(array(body, "habits")).filter { it.has("id") && it.has("label") }
            .map { PageItem("h${it.optInt("id")}", it.optString("label"), forget = "/learned/habits/${it.optInt("id")}") }
        return facts + habits
    }

    /** 0.35: lo que el hub quiere que se le diga («say»), o null si no trae nada. */
    fun dicho(body: String): String? =
        runCatching { JSONObject(body).optString("say") }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
}
