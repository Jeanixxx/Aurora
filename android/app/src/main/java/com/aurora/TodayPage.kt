package com.aurora

import android.app.Activity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** «Hoy», en su propia ventana: lo que viene y lo que pasó, en bloques. Así ya no llena la pantalla principal. */
class TodayPage(private val act: Activity, private val ui: Ui) {
    private val column = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(24)) }
    val view = ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(column) }

    /** Lo vencido sin hacer: (id, día y hora, texto). No forma parte de TodayData para no tocar sus pruebas. */
    private var overdue: List<Triple<Int, String, String>> = emptyList()
    private var overdueCount = 0

    private var last = TodayData()

    /** Lo que se ve es la copia guardada: no se llegó al hub. */
    private var offline = false

    /** Al marcar algo hecho aquí, las demás ventanas se ponen al día. */
    var onChanged: (() -> Unit)? = null

    init { render(TodayData()) }

    fun refresh() {
        if (HubClient.token.isEmpty()) return
        HubClient.get("/today") { r ->
            // 0.24: la última «Hoy» que llegó se guarda; sin conexión se enseña esa (con aviso) en vez de quedar en blanco
            val prefs = act.getSharedPreferences("aurora", android.content.Context.MODE_PRIVATE)
            val body = when {
                r.ok -> r.body.also { prefs.edit().putString("today_cache", it).apply() }
                r.code == 0 -> prefs.getString("today_cache", null)
                else -> null
            }
            offline = !r.ok
            val o = body?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return@get
            val rem = o.optJSONArray("reminders")
            // el saldo y la agenda se leen aquí mismo en el teléfono: no viajan al hub
            val (ok, snap) = AbacoReader.read(act)
            val data = TodayData(
                reminders = (0 until (rem?.length() ?: 0)).mapNotNull { rem!!.optJSONObject(it) }.map { it.optString("due") to it.optString("text") },
                agenda = CalendarReader.events(act, 2).orEmpty(),
                tasks = strings(o.optJSONArray("tasks")), taskCount = o.optInt("task_count"),
                unread = strings(o.optJSONArray("unread")), unreadCount = o.optInt("unread_count"),
                notes = strings(o.optJSONArray("notes")), done = strings(o.optJSONArray("done")),
                available = if (ok) runCatching { JSONObject(snap).getJSONObject("totals").getDouble("available") }.getOrNull() else null,
            )
            val late = o.optJSONArray("overdue")
            val lateItems = (0 until (late?.length() ?: 0)).mapNotNull { late!!.optJSONObject(it) }
                .map { Triple(it.optInt("id"), it.optString("due"), it.optString("text")) }
            val lateCount = o.optInt("overdue_count", lateItems.size)
            act.runOnUiThread { overdue = lateItems; overdueCount = lateCount; last = data; render(data) }
        }
    }

    /** Lo que sonó y nadie marcó hecho: se queda aquí, en rosa, hasta que el señor diga que ya lo hizo. */
    private fun addOverdue() {
        val note = if (overdueCount > overdue.size) " · $overdueCount en total" else ""
        column.addView(TextView(act).apply {
            text = "Vencidos sin hacer$note"; textSize = 13f; typeface = ui.medium; setTextColor(Palette.badText)
            setPadding(ui.dp(4), ui.dp(14), 0, ui.dp(4))
        })
        overdue.asReversed().forEach { (id, due, text) ->
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(ui.dp(16), ui.dp(10), ui.dp(10), ui.dp(10))
                background = ui.fill(Palette.tint(Palette.rose, 0.14f), 16, Palette.alpha(Palette.ink, 18))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(8) }
            }
            row.addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(act).apply { this.text = BoardData.short(due.take(10)) + " " + due.drop(11).take(5); textSize = 12f; setTextColor(Palette.badText) })
                addView(TextView(act).apply { this.text = text; textSize = 15f; setTextColor(Palette.ink); setLineSpacing(0f, 1.2f) })
            })
            row.addView(ui.button("Hecho", Palette.mint, inRow = true) {
                // 0.24.1: el mismo camino que la Agenda: se ve al instante, sin conexión espera en fila y se puede deshacer
                Haptics.play(act, Haptics.Kind.TAP)
                val p = AgendaStore.act(Change("complete", Change.REMINDER, id))
                overdue = overdue.filter { it.first != id }; overdueCount = (overdueCount - 1).coerceAtLeast(0)
                render(last)   // sin volver a pedir «Hoy» en este momento: el hub aún podría no tenerlo
                Notice.show(act, "Hecho: ${text.take(60)}", "Deshacer") { AgendaStore.undo(p); refresh() }
            }.apply { contentDescription = "Marcar hecho: $text" })
            column.addView(row)
        }
    }

    private fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.optString(it) }

    private fun render(data: TodayData) {
        column.removeAllViews()
        column.addView(Headline.make(act, ui, "Hoy", if (offline) "Sin conexión: lo último que guardé" else "Lo que viene y lo que pasó"))
        val blocks = TodayText.blocks(data, LocalDate.now().toString())
        if (overdue.isNotEmpty()) addOverdue()
        if (blocks.isEmpty() && overdue.isEmpty()) column.addView(Headline.empty(act, ui, "Nada por ahora: sin citas, recordatorios, pendientes ni avisos sin leer."))
        blocks.forEach { block ->
            column.addView(TextView(act).apply { text = block.title; textSize = 13f; setTextColor(Palette.mist); setPadding(ui.dp(4), ui.dp(14), 0, ui.dp(4)) })
            column.addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10))
                background = ui.card(16)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                block.lines.forEach { addView(TextView(act).apply { text = it; textSize = 15f; setTextColor(Palette.ink); setLineSpacing(0f, 1.25f); setPadding(0, ui.dp(3), 0, ui.dp(3)) }) }
            })
        }
    }
}
