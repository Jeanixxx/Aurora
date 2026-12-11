package com.aurora

import java.util.Locale

/** Todo lo que la pantalla «Hoy» sabe: lo del hub más la agenda y el saldo, que se leen en el teléfono. */
data class TodayData(
    val reminders: List<Pair<String, String>> = emptyList(),   // (fecha «AAAA-MM-DDTHH:MM:SS», texto) de hoy y mañana
    val agenda: List<AgendaEvent> = emptyList(),
    val tasks: List<String> = emptyList(),
    val taskCount: Int = 0,
    val unread: List<String> = emptyList(),
    val unreadCount: Int = 0,
    val notes: List<String> = emptyList(),
    val done: List<String> = emptyList(),
    val available: Double? = null,
)

data class TodayBlock(val title: String, val lines: List<String>)

/** Las líneas de «Hoy», cortas o completas. Sin Android para poder probarlas en la JVM. [today]: «AAAA-MM-DD». */
object TodayText {
    fun summary(d: TodayData, today: String): List<String> {
        val out = reminders(d, today).take(4).toMutableList()
        out.addAll(agenda(d, today).take(2))
        if (d.taskCount > 0) {
            val word = if (d.taskCount == 1) "pendiente" else "pendientes"
            val more = if (d.taskCount > d.tasks.size) "…" else ""
            out.add("${d.taskCount} $word: ${d.tasks.take(3).joinToString(", ")}$more")
        }
        if (d.unreadCount > 0) out.add(if (d.unreadCount == 1) "1 notificación sin leer" else "${d.unreadCount} notificaciones sin leer")
        money(d)?.let { out.add(it) }
        return out
    }

    fun blocks(d: TodayData, today: String): List<TodayBlock> = listOf(
        TodayBlock("Agenda", agenda(d, today)),
        TodayBlock("Recordatorios", reminders(d, today)),
        TodayBlock("Pendientes", counted(d.tasks, d.taskCount)),
        TodayBlock("Sin leer", counted(d.unread, d.unreadCount)),
        TodayBlock("Notas", d.notes),
        TodayBlock("Lo que hice hoy", d.done),
        TodayBlock("Dinero", listOfNotNull(money(d))),
    ).filter { it.lines.isNotEmpty() }

    private fun day(iso: String, today: String) = if (iso.startsWith(today)) "" else "Mañana "

    private fun reminders(d: TodayData, today: String) =
        d.reminders.map { (due, text) -> "${day(due, today)}${due.substringAfter('T').take(5)}  $text" }

    private fun agenda(d: TodayData, today: String) = d.agenda.map {
        val time = if (it.allDay) "Todo el día" else it.start.substringAfter('T')
        val where = if (it.where.isBlank()) "" else " (${it.where})"
        "${day(it.start, today)}$time  ${it.title}$where"
    }

    private fun counted(shown: List<String>, total: Int) =
        if (total > shown.size) shown + "y ${total - shown.size} más" else shown

    private fun money(d: TodayData) = d.available?.let { "Disponible $" + String.format(Locale.US, "%,.2f", it) }
}
