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
    private const val MAX = 120

    /** Para el hub: (éxito, lista en JSON o motivo del fallo). */
    fun read(ctx: Context, days: Int): Pair<Boolean, String> {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED)
            return false to "falta el permiso de calendario; actívalo en el panel de la app de Aurora"
        val events = events(ctx, days) ?: return false to "el teléfono no dejó leer el calendario"
        val out = JSONArray()
        events.take(40).forEach { out.put(JSONObject().put("title", it.title).put("start", it.start).put("all_day", it.allDay).put("where", it.where)) }
        return true to out.toString()
    }

    /** null si no se pudo leer (sin permiso o error). */
    fun events(ctx: Context, days: Int): List<AgendaEvent>? = between(ctx, LocalDate.now(), days)

    // 0.26: el Calendario y Hoy leen las citas cada vez que se dibujan; se guardan 30 s para no preguntarle al teléfono de más
    private var cached: Triple<String, Long, List<AgendaEvent>?>? = null

    /** Las citas de [days] días desde [first], con lo que dura cada una. null si no se pudo leer (sin permiso o error). */
    fun between(ctx: Context, first: LocalDate, days: Int): List<AgendaEvent>? {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return null
        val key = "$first+$days"
        cached?.let { (k, at, l) -> if (k == key && System.currentTimeMillis() - at < 30_000) return l }
        return query(ctx, first, days).also { cached = Triple(key, System.currentTimeMillis(), it) }
    }

    /** Olvida lo leído (p. ej. al volver a la app: pudo haber citas nuevas). */
    fun forget() { cached = null }

    private fun query(ctx: Context, first: LocalDate, days: Int): List<AgendaEvent>? {
        val zone = ZoneId.systemDefault()
        val today = first
        val from = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = today.plusDays(days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .also { ContentUris.appendId(it, from); ContentUris.appendId(it, to) }.build()
        val columns = arrayOf(
            CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.END,
        )
        return runCatching {
            val out = mutableListOf<AgendaEvent>()
            ctx.contentResolver.query(uri, columns, "${CalendarContract.Calendars.VISIBLE} = 1", null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                while (c.moveToNext() && out.size < MAX) {
                    val allDay = c.getInt(2) == 1
                    val start = AgendaEvent.localIso(c.getLong(1), allDay, zone)
                    if (start.take(10) < today.toString()) continue   // un «todo el día» de ayer se cuela por la zona horaria
                    val minutes = ((c.getLong(4) - c.getLong(1)) / 60_000L).toInt().coerceIn(0, 24 * 60)
                    out.add(AgendaEvent(c.getString(0).orEmpty().ifBlank { "(sin título)" }, start, allDay, c.getString(3).orEmpty(), minutes))
                }
            }
            out.toList()
        }.getOrNull()
    }
}
