package com.aurora

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Una cita del calendario. [start] es «AAAA-MM-DDTHH:MM» en hora del teléfono. Sin Android para probarla en la JVM.
 * 0.26: [minutes] (lo que dura; 0 si no se sabe), para dibujarla en el Calendario y en Hoy junto a lo demás.
 */
data class AgendaEvent(val title: String, val start: String, val allDay: Boolean, val where: String, val minutes: Int = 0) {
    val day get() = start.take(10)
    val time get() = if (allDay || start.length < 16) null else start.substring(11, 16)

    /** Como cosa de la agenda (solo para verla): id negativo [n], sin hora si es de todo el día. */
    fun asItem(n: Int) = Item(-(n + 1), Item.Kind.EVENT, title, day, time, if (allDay) 0 else minutes, where)

    companion object {
        private val format = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

        // Android guarda «todo el día» como medianoche UTC: en hora local caería el día anterior
        fun localIso(millis: Long, allDay: Boolean, zone: ZoneId): String =
            Instant.ofEpochMilli(millis).atZone(if (allDay) ZoneOffset.UTC else zone).format(format)

        /** Las citas de un rango, como cosas de la agenda, con ids que no chocan entre sí. */
        fun items(events: List<AgendaEvent>) = events.mapIndexed { n, e -> e.asItem(n) }
    }
}
