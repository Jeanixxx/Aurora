package com.aurora

import android.app.Activity
import android.app.AlertDialog
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Lo que comparten el calendario y el tablero: pedir /board y las acciones (marcar hecho, mover). */
abstract class BoardView(protected val act: Activity, protected val ui: Ui) {
    protected val column = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(24)) }
    val view = ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(column) }
    protected var board = Board()
    private var asked = 0

    /** Cada ventana la llama en su propio init, después de sus campos (en el init de aquí aún no existen). */
    abstract fun render()

    fun refresh() {
        if (HubClient.token.isEmpty()) return
        val ticket = ++asked
        HubClient.get("/board") { r ->
            if (!r.ok) return@get
            val b = BoardData.parse(r.body)
            act.runOnUiThread {
                if (ticket != asked || act.isDestroyed) return@runOnUiThread
                board = b
                render()
            }
        }
    }

    /** Después de cambiar algo, las dos ventanas se ponen al día. */
    var onChanged: (() -> Unit)? = null

    private fun after(what: String, ok: Boolean) {
        act.runOnUiThread {
            if (ok) { Haptics.play(act, Haptics.Kind.TAP); onChanged?.invoke() ?: refresh() }
            else Toast.makeText(act, "No pude $what. ¿Está encendido el hub?", Toast.LENGTH_LONG).show()
        }
    }

    protected fun complete(item: BoardItem) =
        HubClient.post("/reminders/${item.id}/complete", "{}") { r -> after("marcarlo hecho", r.ok) }

    protected fun move(item: BoardItem, status: String) =
        HubClient.post("/tasks/${item.id}/status", JSONObject().put("status", status).toString()) { r -> after("moverlo", r.ok) }

    /** Tocar una tarjeta: qué se puede hacer con ella. */
    protected fun pick(item: BoardItem) {
        val b = AlertDialog.Builder(act).setTitle(item.text.take(80))
        when (item.kind) {
            BoardItem.Kind.OVERDUE, BoardItem.Kind.REMINDER ->
                b.setMessage(if (item.kind == BoardItem.Kind.OVERDUE) "Sonó el ${BoardData.short(item.day)} a las ${item.time} y no se ha marcado hecho."
                             else "${BoardData.short(item.day)} ${item.time}")
                    .setPositiveButton("Marcar hecho") { _, _ -> complete(item) }
            else -> {
                val options = arrayOf("Por hacer", "En curso", "Hecho")
                val codes = arrayOf("todo", "doing", "done")
                b.setItems(options) { _, which -> move(item, codes[which]) }
            }
        }
        b.setNegativeButton("Cancelar", null).show()
    }

    protected fun section(title: String, note: String = "", accent: Int = Palette.mist) = TextView(act).apply {
        text = if (note.isEmpty()) title else "$title · $note"
        textSize = 13f; typeface = ui.medium; setTextColor(accent); letterSpacing = 0.04f
        setPadding(ui.dp(4), ui.dp(18), 0, ui.dp(4))
    }

    protected fun card(item: BoardItem, label: String = ""): View = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
        val late = item.kind == BoardItem.Kind.OVERDUE
        background = if (late) ui.fill(Palette.alpha(Palette.rose, 40), 18, Palette.rose) else ui.card(18)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(8) }
        if (label.isNotEmpty()) addView(TextView(act).apply { text = label; textSize = 12f; setTextColor(if (late) Palette.badText else Palette.mist) })
        addView(TextView(act).apply {
            text = item.text; textSize = 16f; setTextColor(Palette.ink); setLineSpacing(0f, 1.2f)
            if (item.kind == BoardItem.Kind.DONE) alpha = 0.6f
        })
        minimumHeight = ui.dp(48)
        isClickable = true
        contentDescription = "${if (label.isEmpty()) "" else "$label: "}${item.text}. Toca para cambiarlo."
        setOnClickListener { pick(item) }
    }

    protected fun label(item: BoardItem): String = when (item.kind) {
        BoardItem.Kind.OVERDUE -> "Vencido sin hacer · ${BoardData.short(item.day)} ${item.time}"
        BoardItem.Kind.REMINDER -> "${BoardData.short(item.day)} ${item.time}"
        else -> if (item.day.isEmpty()) "" else if (item.day == board.today) "Para hoy" else "Para el ${BoardData.short(item.day)}"
    }
}

/** El tablero (kanban) de pendientes: por hacer, en curso y hecho. Lo vencido sin hacer va arriba, en rosa. */
class BoardPage(act: Activity, ui: Ui) : BoardView(act, ui) {
    init { render() }

    override fun render() {
        column.removeAllViews()
        val open = board.todo.size + board.doing.size
        column.addView(Headline.make(act, ui, "Tablero", if (open == 0) "Tus pendientes por columna" else "Tus pendientes por columna · $open abiertos"))
        if (board.overdue.isNotEmpty()) {
            column.addView(section("Vencidos sin hacer", "${board.overdue.size}", Palette.badText))
            board.overdue.forEach { column.addView(card(it, label(it))) }
        }
        column.addView(section("Por hacer", "${board.todo.size}"))
        if (board.todo.isEmpty()) column.addView(Headline.empty(act, ui, "Nada por hacer. Dime «agrega a mis pendientes…»."))
        board.todo.forEach { column.addView(card(it, label(it))) }
        column.addView(section("En curso", "${board.doing.size}", Palette.lilac))
        if (board.doing.isEmpty()) column.addView(Headline.empty(act, ui, "Toca un pendiente y elige «En curso»."))
        board.doing.forEach { column.addView(card(it, label(it))) }
        if (board.done.isNotEmpty()) {
            column.addView(section("Hecho", "últimos 7 días", Palette.ok))
            board.done.forEach { column.addView(card(it)) }
        }
    }
}

/** El calendario del mes: cada día con algo lleva un punto; tocar un día muestra lo que tiene. */
class CalendarPage(act: Activity, ui: Ui) : BoardView(act, ui) {
    private var month: LocalDate = LocalDate.now().withDayOfMonth(1)
    private var selected: LocalDate = LocalDate.now()

    init { render() }

    override fun render() {
        column.removeAllViews()
        column.addView(Headline.make(act, ui, "Calendario", "Recordatorios y pendientes con fecha"))
        if (board.overdue.isNotEmpty()) {
            column.addView(section("Vencidos sin hacer", "${board.overdue.size}", Palette.badText))
            board.overdue.take(5).forEach { column.addView(card(it, label(it))) }
        }
        val days = board.byDay()
        column.addView(monthBar())
        column.addView(grid(days))
        val key = selected.toString()
        val title = if (selected == LocalDate.now()) "Hoy" else "${selected.dayOfMonth} de ${selected.month.getDisplayName(TextStyle.FULL, Locale("es", "MX"))}"
        column.addView(section(title))
        val items = days[key].orEmpty()
        if (items.isEmpty()) column.addView(Headline.empty(act, ui, "Nada este día."))
        items.forEach { column.addView(card(it, label(it))) }
    }

    private fun monthBar() = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, ui.dp(14), 0, ui.dp(6))
        fun arrow(t: String, d: Long, desc: String) = TextView(act).apply {
            text = t; textSize = 24f; setTextColor(Palette.lilac); gravity = Gravity.CENTER
            minimumWidth = ui.dp(48); minimumHeight = ui.dp(48); contentDescription = desc
            setOnClickListener { month = month.plusMonths(d); Haptics.play(act, Haptics.Kind.TAP); render() }
        }
        addView(arrow("‹", -1, "Mes anterior"))
        addView(TextView(act).apply {
            val name = month.month.getDisplayName(TextStyle.FULL, Locale("es", "MX"))
            text = "${name.replaceFirstChar { it.uppercase() }} ${month.year}"
            textSize = 18f; typeface = ui.serif; setTextColor(Palette.ink); gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        addView(arrow("›", 1, "Mes siguiente"))
    }

    private fun grid(days: Map<String, List<BoardItem>>) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ui.dp(6), ui.dp(8), ui.dp(6), ui.dp(8))
        background = ui.card(20)
        addView(row(listOf("L", "M", "M", "J", "V", "S", "D").map { d ->
            TextView(act).apply { text = d; textSize = 12f; setTextColor(Palette.mist); gravity = Gravity.CENTER }
        }))
        val lead = month.dayOfWeek.value - 1   // lunes primero
        val total = month.lengthOfMonth()
        val today = LocalDate.now()
        var day = 1 - lead
        while (day <= total) {
            val cells = (0 until 7).map {
                val d = day++
                if (d < 1 || d > total) TextView(act) else cell(month.withDayOfMonth(d), days, today)
            }
            addView(row(cells))
        }
    }

    private fun row(cells: List<View>) = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        cells.forEach { addView(it, LinearLayout.LayoutParams(0, ui.dp(48), 1f)) }
    }

    private fun cell(date: LocalDate, days: Map<String, List<BoardItem>>, today: LocalDate) = TextView(act).apply {
        val items = days[date.toString()].orEmpty()
        val late = items.any { it.kind == BoardItem.Kind.OVERDUE }
        text = if (items.isEmpty()) "${date.dayOfMonth}" else "${date.dayOfMonth}\n•"
        textSize = 14f; gravity = Gravity.CENTER; setLineSpacing(0f, 0.85f)
        setTextColor(if (date == today) Palette.onInk else Palette.ink)
        background = when {
            date == today -> ui.fill(Palette.lilac, 14)
            date == selected -> ui.fill(Palette.alpha(Palette.mint, 60), 14, Palette.mint)
            late -> ui.fill(Palette.alpha(Palette.rose, 50), 14)
            else -> null
        }
        contentDescription = "${date.dayOfMonth}" + if (items.isEmpty()) "" else ", ${items.size} cosas"
        setOnClickListener { selected = date; Haptics.play(act, Haptics.Kind.TAP); render() }
    }
}
