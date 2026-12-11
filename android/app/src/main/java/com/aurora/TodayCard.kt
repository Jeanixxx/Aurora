package com.aurora

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** «Hoy»: de un vistazo lo que viene; al tocar el título, todo en bloques. Se oculta si no hay nada. */
class TodayCard(private val act: Activity, private val ui: Ui) {
    private var data = TodayData()
    private var expanded = false
    private val body = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    // ocupa lo que pide el contenido, hasta menos de media pantalla: el chat no desaparece
    private val scroll = object : ScrollView(act) {
        override fun onMeasure(width: Int, height: Int) {
            val max = (resources.displayMetrics.heightPixels * 0.45f).toInt()
            super.onMeasure(width, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST))
        }
    }.apply { addView(body) }
    private val toggle = TextView(act).apply { textSize = 13f; setTextColor(Palette.mist) }
    private val header = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        minimumHeight = ui.dp(48)
        gravity = android.view.Gravity.CENTER_VERTICAL
        addView(TextView(act).apply { text = "Hoy"; textSize = 15f; typeface = ui.medium; setTextColor(Palette.ink) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(toggle)
        setOnClickListener { expanded = !expanded; render() }
    }
    val view = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(12))
        background = ui.card(20)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(10) }
        addView(header)
        addView(scroll)
    }

    fun refresh() {
        if (HubClient.token.isEmpty()) return
        HubClient.get("/today") { r ->
            val o = (if (r.ok) runCatching { JSONObject(r.body) }.getOrNull() else null) ?: return@get
            val rem = o.optJSONArray("reminders")
            // el saldo y la agenda se leen aquí mismo en el teléfono: no viajan al hub
            val (ok, snap) = AbacoReader.read(act)
            val fresh = TodayData(
                reminders = (0 until (rem?.length() ?: 0)).mapNotNull { rem!!.optJSONObject(it) }.map { it.optString("due") to it.optString("text") },
                agenda = CalendarReader.events(act, 2).orEmpty(),
                tasks = strings(o.optJSONArray("tasks")),
                taskCount = o.optInt("task_count"),
                unread = strings(o.optJSONArray("unread")),
                unreadCount = o.optInt("unread_count"),
                notes = strings(o.optJSONArray("notes")),
                done = strings(o.optJSONArray("done")),
                available = if (ok) runCatching { JSONObject(snap).getJSONObject("totals").getDouble("available") }.getOrNull() else null,
            )
            act.runOnUiThread { data = fresh; render() }
        }
    }

    /** Al hablar o escribir, «Hoy» se pliega: abierta le quitaba el lugar al chat y al teclado. */
    fun collapse() {
        if (expanded) { expanded = false; render() }
    }

    private fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.optString(it) }

    private fun render() {
        val today = LocalDate.now().toString()
        val blocks = TodayText.blocks(data, today)
        view.visibility = if (blocks.isEmpty()) View.GONE else View.VISIBLE
        toggle.text = if (expanded) "Ver menos" else "Ver todo"
        header.contentDescription = "Hoy. ${toggle.text}"
        body.removeAllViews()
        if (!expanded) body.addView(lines(TodayText.summary(data, today).ifEmpty { listOf("Hay notas y actividad de hoy.") }))
        else blocks.forEachIndexed { i, block ->
            body.addView(TextView(act).apply {
                text = block.title
                textSize = 13f
                setTextColor(Palette.mist)
                if (i > 0) setPadding(0, ui.dp(12), 0, 0)
            })
            body.addView(lines(block.lines))
        }
    }

    private fun lines(items: List<String>) = TextView(act).apply {
        text = items.joinToString("\n")
        textSize = 15f
        setTextColor(Palette.ink)
        setLineSpacing(0f, 1.3f)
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
