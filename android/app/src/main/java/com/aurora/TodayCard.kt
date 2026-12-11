package com.aurora

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.time.LocalDate

/** «Hoy» de un vistazo: lo que viene, los pendientes y el dinero disponible. Se oculta si no hay nada. */
class TodayCard(private val act: Activity, private val ui: Ui) {
    private val body = TextView(act).apply { textSize = 15f; setTextColor(Palette.ink); setLineSpacing(0f, 1.3f) }
    val view = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
        background = ui.card(20)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(10) }
        addView(TextView(act).apply { text = "Hoy"; textSize = 13f; setTextColor(Palette.mist) })
        addView(body)
    }

    fun refresh() {
        if (HubClient.token.isEmpty()) return
        HubClient.get("/today") { r ->
            val o = (if (r.ok) runCatching { JSONObject(r.body) }.getOrNull() else null) ?: return@get
            val rem = o.optJSONArray("reminders")
            val reminders = (0 until (rem?.length() ?: 0)).mapNotNull { rem!!.optJSONObject(it) }.map { it.optString("due") to it.optString("text") }
            val tasks = o.optJSONArray("tasks")
            val names = (0 until (tasks?.length() ?: 0)).map { tasks!!.optString(it) }
            // el saldo se lee aquí mismo de Ábaco: no viaja al hub
            val (ok, snap) = AbacoReader.read(act)
            val available = if (ok) runCatching { JSONObject(snap).getJSONObject("totals").getDouble("available") }.getOrNull() else null
            val lines = TodayText.lines(reminders, names, o.optInt("task_count"), available, LocalDate.now().toString())
            act.runOnUiThread {
                body.text = lines.joinToString("\n")
                view.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
            }
        }
    }
}

/** Botones para contestar «¿La envío?» o «¿Anoto…?» sin dictar ni teclear. */
class ConfirmBar(act: Activity, ui: Ui, onYes: () -> Unit, onNo: () -> Unit, onChange: () -> Unit) {
    val view = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        visibility = View.GONE
        val buttons = listOf(
            ui.button("Sí", Palette.mint, primary = true) { hide(); onYes() },
            ui.button("Cambiar", Palette.lilac) { hide(); onChange() },
            ui.button("No", Palette.rose) { hide(); onNo() },
        )
        buttons.forEachIndexed { i, b ->
            addView(b, LinearLayout.LayoutParams(0, ui.dp(48), 1f).apply { if (i > 0) leftMargin = ui.dp(8); bottomMargin = ui.dp(8) })
        }
    }

    fun show() { view.visibility = View.VISIBLE }
    fun hide() { view.visibility = View.GONE }
}
