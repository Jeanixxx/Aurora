package com.aurora

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Una cita del calendario. [start] es «AAAA-MM-DDTHH:MM» en hora del teléfono. Sin Android para probarla en la JVM. */
data class AgendaEvent(val title: String, val start: String, val allDay: Boolean, val where: String) {
    companion object {
        private val format = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

        // Android guarda «todo el día» como medianoche UTC: en hora local caería el día anterior
        fun localIso(millis: Long, allDay: Boolean, zone: ZoneId): String =
            Instant.ofEpochMilli(millis).atZone(if (allDay) ZoneOffset.UTC else zone).format(format)
    }
}
