package com.aurora

/**
 * Las tarjetas de Hoy (0.26): lo mismo que el Calendario enseña en el día de hoy (recordatorios, pendientes con fecha de hoy,
 * vencidos y citas del teléfono), en el orden en que pasan. Lógica pura: se prueba en la JVM.
 */
data class TodayCard(val key: String, val kind: Kind, val title: String, val time: String?, val end: String?, val where: String,
                     val done: Boolean, val late: Boolean, val item: Item?) {
    enum class Kind { REMINDER, TASK, EVENT }
}

object TodayCards {
    /** [events]: citas del calendario del teléfono (de cualquier día; aquí solo cuentan las de [today]). */
    fun build(s: AgendaState, events: List<AgendaEvent>, today: String, nowKey: String): List<TodayCard> = TODO()

    /** «3 de 7»: cuántas faltan y cuántas hay (las citas no se marcan, cuentan como pendientes hasta que pasan). */
    fun progress(cards: List<TodayCard>, nowKey: String): Pair<Int, Int> = TODO()
}
