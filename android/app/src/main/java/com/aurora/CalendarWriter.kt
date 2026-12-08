package com.aurora

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/** Crea citas en el calendario del teléfono (que ya se sincroniza con Google). Devuelve (éxito, detalle). */
object CalendarWriter {
    fun add(ctx: Context, title: String, startIso: String, endIso: String): Pair<Boolean, String> {
        if (ctx.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) != PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED
        ) return false to "falta el permiso de calendario; ábrelo en la app de Aurora"
        val calId = pickCalendar(ctx) ?: return false to "no encontré un calendario editable en el teléfono"
        return try {
            val zone = ZoneId.systemDefault()
            val start = LocalDateTime.parse(startIso).atZone(zone).toInstant().toEpochMilli()
            val end = LocalDateTime.parse(endIso).atZone(zone).toInstant().toEpochMilli()
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calId)
                put(CalendarContract.Events.TITLE, title)
                put(CalendarContract.Events.DTSTART, start)
                put(CalendarContract.Events.DTEND, end)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            }
            if (ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values) != null) true to "ok"
            else false to "Android rechazó crear la cita"
        } catch (e: Exception) {
            false to "falló al crear la cita: ${e.message}"
        }
    }

    /** Calendario principal con permiso de escritura. */
    private fun pickCalendar(ctx: Context): Long? {
        val projection = arrayOf(CalendarContract.Calendars._ID)
        val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}"
        ctx.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI, projection, selection, null,
            "${CalendarContract.Calendars.IS_PRIMARY} DESC",
        )?.use { c -> if (c.moveToFirst()) return c.getLong(0) }
        return null
    }
}
