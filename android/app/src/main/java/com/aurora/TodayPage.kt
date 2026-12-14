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

    init { render(TodayData()) }

    fun refresh() {
        if (HubClient.token.isEmpty()) return
        HubClient.get("/today") { r ->
            val o = (if (r.ok) runCatching { JSONObject(r.body) }.getOrNull() else null) ?: return@get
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
            act.runOnUiThread { render(data) }
        }
    }

    private fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.optString(it) }

    private fun render(data: TodayData) {
        column.removeAllViews()
        column.addView(Headline.make(act, ui, "Hoy", "Lo que viene y lo que pasó"))
        val blocks = TodayText.blocks(data, LocalDate.now().toString())
        if (blocks.isEmpty()) column.addView(Headline.empty(act, ui, "Nada por ahora: sin citas, recordatorios, pendientes ni avisos sin leer."))
        blocks.forEach { block ->
            column.addView(TextView(act).apply { text = block.title; textSize = 13f; setTextColor(Palette.mist); setPadding(ui.dp(4), ui.dp(14), 0, ui.dp(4)) })
            column.addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10))
                background = ui.card(18)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                block.lines.forEach { addView(TextView(act).apply { text = it; textSize = 15f; setTextColor(Palette.ink); setLineSpacing(0f, 1.25f); setPadding(0, ui.dp(3), 0, ui.dp(3)) }) }
            })
        }
    }
}
