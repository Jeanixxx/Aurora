package com.aurora

import org.json.JSONObject
import java.util.Locale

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
    fun build(s: AgendaState, events: List<AgendaEvent>, today: String, nowKey: String): List<TodayCard> {
        // lo de días anteriores que sonó y nadie marcó: va primero, como la franja rosa del Calendario
        val late = s.items.filter { it.isReminder && it.occurrence == 0 && Agenda.isOver(it, nowKey) && it.day != today }
            .sortedBy(Agenda::sortKey).map { card(it, nowKey) }
        val mine = Agenda.itemsOn(s.items, today).filter { !it.isEvent }.map { card(it, nowKey) }
        val cites = events.filter { it.day == today }.mapIndexed { n, e ->
            val end = e.time?.let { t -> Agenda.hm(minOf(Agenda.mins(t) + maxOf(e.minutes, 0), 1439)) }?.takeIf { e.minutes > 0 }
            TodayCard("e$n", TodayCard.Kind.EVENT, e.title, e.time, end, e.where, done = false, late = false, item = null)
        }
        // por hora; lo que no tiene hora (pendientes del día, citas de todo el día) después; lo hecho al final
        val open = (mine + cites).filter { !it.done }.sortedWith(compareBy({ it.time == null }, { it.time ?: "" }))
        val done = (mine + cites).filter { it.done }.sortedBy { it.time ?: "99" }
        return late + open + done
    }

    private fun card(i: Item, nowKey: String): TodayCard {
        val kind = if (i.isReminder) TodayCard.Kind.REMINDER else TodayCard.Kind.TASK
        val end = if (i.time != null && i.dur > 0) Agenda.hm(minOf(Agenda.mins(i.time) + i.dur, 1439)) else null
        return TodayCard(i.key, kind, i.title, i.time, end, i.note, i.isDone, Agenda.isOver(i, nowKey), i)
    }

    /** «3 de 7»: cuántas ya pasaron o se hicieron y cuántas hay (una cita cuenta como hecha cuando ya terminó). */
    fun progress(cards: List<TodayCard>, nowKey: String): Pair<Int, Int> {
        val now = nowKey.drop(11).take(5)
        val finished = cards.count { c ->
            when (c.kind) {
                TodayCard.Kind.EVENT -> (c.end ?: c.time)?.let { it <= now } ?: false
                else -> c.done
            }
        }
        return finished to cards.size
    }

    /** La tarjeta de arriba: («Disponible $3,258.00», «Efectivo $2,160.00 · Débito $1,098.15») de la copia de Ábaco. */
    fun money(json: String?): Pair<String, String>? {
        val o = json?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val t = o.optJSONObject("totals") ?: return null
        if (!t.has("available")) return null
        val accounts = o.optJSONArray("accounts")
        val detail = (0 until (accounts?.length() ?: 0)).mapNotNull { accounts?.optJSONObject(it) }
            .filter { it.has("name") && it.has("balance") }.take(3)
            .joinToString(" · ") { "${it.optString("name")} ${cash(it.optDouble("balance"))}" }
        return "Disponible ${cash(t.optDouble("available"))}" to detail
    }

    fun cash(v: Double): String = (if (v < 0) "-$" else "$") + String.format(Locale.US, "%,.2f", kotlin.math.abs(v))

    /** 0.27: el mosaico del dinero: («$3,258.00», «Efectivo $2,160.00 · Débito $1,098.15») o null sin copia de Ábaco. */
    fun moneyTile(json: String?): Pair<String, String>? = money(json)?.let { (main, detail) -> main.removePrefix("Disponible ").trim() to detail }

    /** 0.27: los otros mosaicos de Hoy, de la misma agenda: compras que faltan y tus 3 de hoy. */
    data class Tiles(val shopping: Int, val shoppingNames: List<String>, val tops: Int, val topNames: List<String>)

    fun tiles(s: AgendaState, today: String): Tiles {
        val shop = Shopping.view(s.items, null)
        val names = shop.groups.flatMap { it.second }.map { it.title }
        val tops = Agenda.topList(Agenda.chores(s.items), today).filter { it.status != Item.Status.DONE }
        return Tiles(shop.open, names.take(3), tops.size, tops.map { it.title }.take(2))
    }

    /** «Buenas tardes» y la fecha con lo hecho: «Martes 22 de diciembre · 3 de 8 hechas». */
    fun header(hour: Int, today: String, gone: Int, total: Int, online: Boolean): Pair<String, String> {
        val date = Agenda.longDate(today)
        val sub = when {
            !online -> "$date · sin conexión, lo último que guardé"
            total == 0 -> date
            gone == total -> "$date · todo listo"
            else -> "$date · $gone de $total"
        }
        return Greeting.forHour(hour) to sub
    }
}
