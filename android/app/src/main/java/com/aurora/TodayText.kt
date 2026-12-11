package com.aurora

import java.util.Locale

/** Las líneas de la tarjeta «Hoy». Sin Android para poder probarlas en la JVM. */
object TodayText {
    /** [reminders]: (fecha «AAAA-MM-DDTHH:MM:SS», texto) de hoy y mañana; [today]: «AAAA-MM-DD». */
    fun lines(reminders: List<Pair<String, String>>, tasks: List<String>, taskCount: Int, available: Double?, today: String): List<String> {
        val out = reminders.take(4).map { (due, text) ->
            val day = if (due.startsWith(today)) "" else "Mañana "
            "$day${due.substringAfter('T').take(5)}  $text"
        }.toMutableList()
        if (taskCount > 0) {
            val word = if (taskCount == 1) "pendiente" else "pendientes"
            val more = if (taskCount > tasks.size) "…" else ""
            out.add("$taskCount $word: ${tasks.joinToString(", ")}$more")
        }
        if (available != null) out.add("Disponible $" + String.format(Locale.US, "%,.2f", available))
        return out
    }
}
