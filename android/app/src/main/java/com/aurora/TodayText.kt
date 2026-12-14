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

/** Las líneas de «Hoy», en bloques. Sin Android para poder probarlas en la JVM. [today]: «AAAA-MM-DD». */
object TodayText {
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
