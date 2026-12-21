package com.aurora

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * Recordatorios (0.24): «Siguiente: en 45 min», «Sin marcar» con «Pasar todo a mañana», y Hoy / Mañana / Esta semana /
 * Más adelante. Deslizar a la derecha marca hecho, a la izquierda borra; tocar la fila abre sus acciones (la alternativa).
 */
class RemindersTab(page: AgendaPage) : AgendaTab(page) {
    private var expanded: String? = null
    private val ticker = Runnable { tick() }

    override fun subtitle(): String {
        val v = Agenda.reminderView(AgendaStore.state.items, AgendaStore.today(), nowKey())
        return "Lo que viene · ${v.open}"
    }

    private fun tick() {
        view.removeCallbacks(ticker)
        if (!view.isAttachedToWindow) return
        // con el dedo encima (deslizando una fila) se espera: rehacer la lista cortaría el gesto
        if (page.busy) { view.postDelayed(ticker, 2000); return }
        render(false)
        page.refreshTitle()
    }

    override fun render(entering: Boolean) {
        staggered.clear()
        column.removeAllViews()
        val s = AgendaStore.state
        val today = AgendaStore.today()
        val v = Agenda.reminderView(s.items, today, nowKey())
        val nowMin = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        if (s.items.none { it.isReminder && it.occurrence == 0 }) {
            column.addView(empty(if (s.loaded) "No tienes recordatorios próximos. Dime «recuérdame…» y aparecerá aquí." else "Aún no llegan tus recordatorios del hub."))
            return
        }
        v.next?.let { n ->
            val hero = kit.row().apply {
                background = kit.surface(16, Palette.tint(Palette.lilac, 0.24f))
                setPadding(kit.dp(16), kit.dp(14), kit.dp(16), kit.dp(14))
                addView(kit.column().apply {
                    addView(kit.text("Siguiente", 12f, Palette.mist))
                    addView(kit.text("en ${Agenda.countdown(n, today, nowMin)}", 24f, Palette.ink).apply { typeface = kit.ui.serif })
                })
                addView(View(act), kit.lp(0, 1, weight = 1f))
                addView(kit.column().apply {
                    gravity = Gravity.END
                    addView(kit.text(n.title, 15f, Palette.ink, bold = true, lines = 2).apply { gravity = Gravity.END })
                    addView(kit.text("${Agenda.dayLabel(n.day!!, today)} · ${n.time}", 12f, Palette.mist).apply { gravity = Gravity.END })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f))
                contentDescription = "Siguiente: ${n.title}, en ${Agenda.countdown(n, today, nowMin)}"
            }
            column.addView(hero, kit.lp(top = 6)); staggered.add(hero)
        }
        if (v.over.isNotEmpty()) {
            val group = kit.column().apply { background = kit.surface(16, Palette.tint(Palette.rose, 0.14f)); setPadding(kit.dp(10), 0, kit.dp(10), kit.dp(10)) }
            group.addView(kit.groupHead("Sin marcar", v.over.size, Palette.badText))
            v.over.forEach { group.addView(row(it, today, over = true)) }
            group.addView(kit.action("Pasar todo a mañana") { allTomorrow(v.over) }, kit.lp(top = 8))
            column.addView(group, kit.lp(top = 12)); staggered.add(group)
        }
        group("Hoy", v.today, today, false)
        group("Mañana", v.tomorrow, today, false)
        group("Esta semana", v.week, today, true)
        group("Más adelante", v.later, today, true)
        // la cuenta regresiva se pone al día cada minuto mientras la ves
        view.removeCallbacks(ticker)
        view.postDelayed(ticker, 60_000L - (System.currentTimeMillis() % 60_000L))
    }

    private fun group(title: String, items: List<Item>, today: String, showDay: Boolean) {
        if (items.isEmpty()) return
        column.addView(kit.groupHead(title, items.size).also { staggered.add(it) })
        items.forEach { column.addView(row(it, today, showDay = showDay).also { r -> staggered.add(r) }) }
    }

    private fun row(i: Item, today: String, over: Boolean = false, showDay: Boolean = false): View {
        val sub = listOfNotNull(if (showDay || over) Agenda.dayLabel(i.day!!, today) else null, Agenda.repeatLabel(i.repeat)?.let { "↻ $it" })
            .joinToString(" · ")
        val tone = if (over) Tone.OVERDUE else Tone.REMINDER
        val front = kit.row().apply {
            background = kit.surface(12, if (over) Palette.tint(Palette.rose, 0.24f) else Palette.surface)
            setPadding(0, kit.dp(10), kit.dp(12), kit.dp(10))
            minimumHeight = kit.dp(56)
            addView(kit.text(i.time.orEmpty(), 14f, Palette.ink, bold = true).apply { setPadding(kit.dp(12), 0, kit.dp(8), 0); minWidth = kit.dp(60) })
            addView(kit.stripe(kit.color(tone)).apply { layoutParams = LinearLayout.LayoutParams(kit.dp(4), kit.dp(32)).apply { rightMargin = kit.dp(10) } })
            addView(kit.column().apply {
                addView(kit.text(i.title, 15f, Palette.ink, lines = 2).apply { if (i.done) paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG })
                if (sub.isNotEmpty()) addView(kit.text(sub, 12f, Palette.mist))
                if (over) addView(kit.text("Vencido", 12f, Palette.ink, bold = true))   // el color no es el único aviso
            }, kit.lp(0, weight = 1f))
            if (i.done) addView(kit.text("✓", 18f, Palette.ink).apply { contentDescription = "Hecho" })
            isClickable = true
            kit.press(this)   // tocar la fila la hunde un poco, como las notas y los botones
            contentDescription = "${i.title}, ${i.time}" + (if (sub.isNotEmpty()) ", $sub" else "") + (if (over) ", vencido" else "") + (if (i.done) ", hecho" else "") +
                ". Toca para ver acciones."
            setOnClickListener { toggle(i.key) }
            if (i.done) alpha = 0.7f
        }
        val swipe = SwipeRow(act, kit, front,
            onRight = { if (i.done) reopen(i) else done(i) },
            onLeft = { page.remove(i) },
            rightLabel = if (i.done) "Reabrir" else "Hecho")
        front.accessAction(R_DONE, if (i.done) "Reabrir" else "Marcar hecho") { if (i.done) reopen(i) else done(i) }
        front.accessAction(R_DELETE, "Borrar") { page.remove(i) }
        val actions = kit.column().apply {
            setPadding(kit.dp(4), kit.dp(8), 0, kit.dp(4))
            val history = kit.action("Historial") { expanded = null; page.history(Change.REMINDER, i.id, i.title) }
            val list = if (i.done) listOf(kit.action("Reabrir") { reopen(i) }, kit.action("Borrar", bad = true) { page.remove(i) }, history)
            else listOf(kit.action("Hecho", main = true) { done(i) }, kit.action("+10 min") { snooze(i) },
                        kit.action("Mañana") { tomorrow(i) }, kit.action("Borrar", bad = true) { page.remove(i) }, history)
            // 0.26: de tres en tres (con «Historial» ya no caben en un renglón)
            list.chunked(3).forEachIndexed { n, three ->
                val line = kit.row()
                three.forEach { line.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = kit.dp(6) }) }
                repeat(3 - three.size) { line.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f).apply { rightMargin = kit.dp(6) }) }
                addView(line, kit.lp(top = if (n == 0) 0 else 6))
            }
            visibility = if (over || expanded == i.key) View.VISIBLE else View.GONE
            tag = "acts"
        }
        return kit.column().apply {
            tag = i.key
            addView(swipe)
            addView(actions)
            layoutParams = kit.lp(top = 8)
        }
    }

    private fun toggle(key: String) {
        val was = expanded
        expanded = if (was == key) null else key
        listOfNotNull(was, expanded).forEach { k ->
            find(k)?.findViewWithTag<View>("acts")?.let { a ->
                val over = Agenda.isOver(AgendaStore.state.items.firstOrNull { it.key == k } ?: return@let, nowKey())
                if (!over) kit.expand(a, k == expanded)
            }
        }
    }

    private fun done(i: Item) { expanded = null; page.change(Change("complete", Change.REMINDER, i.id), "Hecho: ${i.title}") }
    private fun reopen(i: Item) { expanded = null; page.change(Change("reopen", Change.REMINDER, i.id), "Reabierto: ${i.title}") }

    private fun snooze(i: Item) {
        expanded = null
        val now = java.time.LocalDateTime.now().plusMinutes(10)
        val t = "%02d:%02d".format(now.hour, now.minute)
        page.change(Change("reschedule", Change.REMINDER, i.id, mapOf("day" to now.toLocalDate().toString(), "time" to t, "confirm_early" to true)), "Sonará a las $t")
    }

    private fun tomorrow(i: Item) {
        expanded = null
        val today = AgendaStore.today()
        val d = if ((i.day ?: today) > today) Agenda.add(i.day!!, 1) else Agenda.add(today, 1)
        page.change(Change("reschedule", Change.REMINDER, i.id, mapOf("day" to d, "time" to i.time)), "Pasó a ${Agenda.dayLabel(d, today).lowercase()}")
    }

    /** «Pasar todo a mañana»: cada vencido a mañana con su misma hora; «Deshacer» los regresa. */
    private fun allTomorrow(over: List<Item>) {
        val tm = Agenda.add(AgendaStore.today(), 1)
        val done = over.map { AgendaStore.act(Change("reschedule", Change.REMINDER, it.id, mapOf("day" to tm, "time" to it.time))) }
        page.say(if (over.size == 1) "1 pasó a mañana" else "${over.size} pasaron a mañana") { done.forEach { AgendaStore.undo(it) } }
    }

    companion object {
        val R_DONE = View.generateViewId()
        val R_DELETE = View.generateViewId()
    }
}
