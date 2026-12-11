package com.aurora

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/** Lee las citas del calendario del teléfono, de hoy en adelante. Solo lectura. */
object CalendarReader {
    private const val MAX = 40

    /** Para el hub: (éxito, lista en JSON o motivo del fallo). */
    fun read(ctx: Context, days: Int): Pair<Boolean, String> {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED)
            return false to "falta el permiso de calendario; actívalo en el panel de la app de Aurora"
        val events = events(ctx, days) ?: return false to "el teléfono no dejó leer el calendario"
        val out = JSONArray()
        events.forEach { out.put(JSONObject().put("title", it.title).put("start", it.start).put("all_day", it.allDay).put("where", it.where)) }
        return true to out.toString()
    }

    /** null si no se pudo leer (sin permiso o error). */
    fun events(ctx: Context, days: Int): List<AgendaEvent>? {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return null
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now()
        val from = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = today.plusDays(days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .also { ContentUris.appendId(it, from); ContentUris.appendId(it, to) }.build()
        val columns = arrayOf(
            CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION,
        )
        return runCatching {
            val out = mutableListOf<AgendaEvent>()
            ctx.contentResolver.query(uri, columns, "${CalendarContract.Calendars.VISIBLE} = 1", null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                while (c.moveToNext() && out.size < MAX) {
                    val allDay = c.getInt(2) == 1
                    val start = AgendaEvent.localIso(c.getLong(1), allDay, zone)
                    if (start.take(10) < today.toString()) continue   // un «todo el día» de ayer se cuela por la zona horaria
                    out.add(AgendaEvent(c.getString(0).orEmpty().ifBlank { "(sin título)" }, start, allDay, c.getString(3).orEmpty()))
                }
            }
            out.toList()
        }.getOrNull()
    }
}
