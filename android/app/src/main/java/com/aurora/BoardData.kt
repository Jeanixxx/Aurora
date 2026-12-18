package com.aurora

import org.json.JSONArray
import org.json.JSONObject

/** Una cosa del calendario o del tablero: un recordatorio (vencido o próximo) o un pendiente. */
data class BoardItem(val kind: Kind, val id: Int, val text: String, val day: String, val time: String = "") {
    enum class Kind { OVERDUE, REMINDER, TODO, DOING, DONE }
}

data class Board(
    val today: String = "",
    val overdue: List<BoardItem> = emptyList(),
    val reminders: List<BoardItem> = emptyList(),
    val todo: List<BoardItem> = emptyList(),
    val doing: List<BoardItem> = emptyList(),
    val done: List<BoardItem> = emptyList(),
) {
    /** Lo que cae en cada día (AAAA-MM-DD): recordatorios, vencidos en su día y pendientes con fecha. */
    fun byDay(): Map<String, List<BoardItem>> =
        (overdue + reminders + todo.filter { it.day.isNotEmpty() } + doing.filter { it.day.isNotEmpty() })
            .groupBy { it.day }
            .mapValues { (_, v) -> v.sortedWith(compareBy({ it.kind != BoardItem.Kind.OVERDUE }, { it.time })) }
}

/** El JSON de /board del hub. Un dato con otra forma se salta en vez de cerrar la app. Sin Android: se prueba en la JVM. */
object BoardData {
    private fun objects(a: JSONArray?) = (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) }

    private fun reminder(o: JSONObject, kind: BoardItem.Kind): BoardItem? {
        val due = o.optString("due")
        if (!o.has("id") || due.length < 10) return null
        return BoardItem(kind, o.optInt("id"), o.optString("text"), due.substring(0, 10), if (due.length >= 16) due.substring(11, 16) else "")
    }

    private fun task(o: JSONObject, kind: BoardItem.Kind): BoardItem? {
        if (!o.has("id")) return null
        val day = o.optString("day").takeIf { it.length >= 10 && it != "null" }?.substring(0, 10).orEmpty()
        return BoardItem(kind, o.optInt("id"), o.optString("text"), day)
    }

    fun parse(body: String): Board {
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return Board()
        val t = o.optJSONObject("tasks")
        return Board(
            today = o.optString("today"),
            overdue = objects(o.optJSONArray("overdue")).mapNotNull { reminder(it, BoardItem.Kind.OVERDUE) },
            reminders = objects(o.optJSONArray("reminders")).mapNotNull { reminder(it, BoardItem.Kind.REMINDER) },
            todo = objects(t?.optJSONArray("todo")).mapNotNull { task(it, BoardItem.Kind.TODO) },
            doing = objects(t?.optJSONArray("doing")).mapNotNull { task(it, BoardItem.Kind.DOING) },
            done = objects(t?.optJSONArray("done")).mapNotNull { task(it, BoardItem.Kind.DONE) },
        )
    }

    /** «2026-12-18» → «18/12». */
    fun short(day: String) = if (day.length >= 10) "${day.substring(8, 10)}/${day.substring(5, 7)}" else day
}
