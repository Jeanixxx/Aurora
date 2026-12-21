package com.aurora

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Calendario (0.24): Día (línea de tiempo que cabe en una pantalla), Semana (7 columnas de tarjetas de una línea) y Mes
 * (puntos, «Sin fecha» y el cronograma del mes). Siempre entra en el Día de hoy.
 *
 * Toque: «Mover a…» (la alternativa a arrastrar). Mantener 420 ms: tarjeta de detalle; si luego mueves el dedo, se arrastra a
 * otra hora, otro día, «Sin hora» (solo pendientes) o la papelera. Todo cambio ofrece «Deshacer».
 */
class CalendarTab(page: AgendaPage) : AgendaTab(page) {
    private var mode = "day"
    private var cur = AgendaStore.today()
    private var full = false
    private var noTimeOpen = false
    private var noDateOpen = true
    private var peekFrom = -1
    private var targets = mutableListOf<Pair<View, (Float, Float) -> Change?>>()
    private var dragged: Item? = null

    /** Lo que pidió Aurora («la semana del 22»). Sin fecha, hoy. */
    fun show(view: String?, date: String?) {
        if (view != null) mode = view
        if (date != null) cur = date
        else if (view != null) cur = AgendaStore.today()
    }

    override fun subtitle() = ""

    fun currentDay() = cur

    override fun render(entering: Boolean) {
        staggered.clear()
        column.removeAllViews()
        targets = mutableListOf()
        val today = AgendaStore.today()
        val bar = kit.row().apply {
            addView(kit.segmented(listOf("Día", "Semana", "Mes"), listOf("day", "week", "month").indexOf(mode)) { i ->
                mode = listOf("day", "week", "month")[i]; page.lastTouch = System.currentTimeMillis(); render(true); stagger()
            }, kit.lp(0, weight = 1f))
            addView(kit.action("Hoy") { cur = today; mode = if (mode == "month") "month" else mode; render(true); stagger() },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = kit.dp(8) })
        }
        column.addView(bar, kit.lp(top = 4))
        val label = when (mode) {
            "day" -> Agenda.longDate(cur) + if (cur == today) " · Hoy" else ""
            "week" -> Agenda.weekTitle(cur)
            else -> Agenda.monthTitle(cur)
        }
        column.addView(kit.row().apply {
            setPadding(0, kit.dp(6), 0, kit.dp(2))
            addView(arrow("‹", -1, if (mode == "day") "Día anterior" else if (mode == "week") "Semana anterior" else "Mes anterior"))
            addView(kit.text(label, 17f, Palette.ink).apply { typeface = kit.ui.serif; gravity = Gravity.CENTER; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }, kit.lp(0, weight = 1f))
            addView(arrow("›", 1, if (mode == "day") "Día siguiente" else if (mode == "week") "Semana siguiente" else "Mes siguiente"))
        })
        when (mode) { "day" -> day(today); "week" -> week(today); else -> month(today) }
    }

    private fun arrow(t: String, n: Int, desc: String) = TextView(act).apply {
        text = t; textSize = 26f; gravity = Gravity.CENTER; setTextColor(Palette.lilacInk)
        minWidth = kit.dp(48); minHeight = kit.dp(48); contentDescription = desc
        kit.press(this)
        setOnClickListener {
            cur = when (mode) { "day" -> Agenda.add(cur, n); "week" -> Agenda.add(cur, 7 * n); else -> Agenda.addMonths(cur, n) }
            page.lastTouch = System.currentTimeMillis()
            render(false)
            kit.enter(column, n)
        }
    }

    // ---------------------------------------------------------------- día

    /** 0.26: las citas del calendario del teléfono de [days] días desde [first], como cosas de la agenda (solo para verlas). */
    private fun events(first: String, days: Int) = AgendaEvent.items(CalendarReader.between(act, Agenda.date(first), days).orEmpty())

    private fun day(today: String) {
        val s = AgendaStore.state
        val nowMin = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        val evs = events(cur, 1).filter { it.day == cur }
        val on = Agenda.itemsOn(s.items + evs.filter { it.time != null }, cur)
        val noTime = on.filter { it.time == null }
        // panel «Sin hora» con el botón «24 h»
        val chips = chipsRow(noTime, "Todo tiene hora.")
        val panel = panel("Sin hora", noTime.size, noTimeOpen, "Mantén uno y suéltalo en una hora de la línea de tiempo.", chips,
                          extra = kit.chip("24 h", full) { full = !full; render(false) }.apply { contentDescription = if (full) "Ver solo lo del día" else "Ver las 24 horas" }) { noTimeOpen = it }
        column.addView(panel, kit.lp(top = 6)); staggered.add(panel)
        evs.filter { it.time == null }.takeIf { it.isNotEmpty() }?.let { allDay ->
            val strip = kit.row().apply {
                background = kit.surface(12, Palette.tint(Palette.peach, 0.24f))
                setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10)); minimumHeight = kit.dp(48)
                addView(kit.text("Todo el día", 12f, Palette.ink, bold = true).apply { setPadding(0, 0, kit.dp(8), 0) })
                addView(kit.text(allDay.joinToString(" · ") { it.title }, 14f, Palette.ink, lines = 2), kit.lp(0, weight = 1f))
                contentDescription = "Citas de todo el día: " + allDay.joinToString(", ") { it.title }
            }
            column.addView(strip, kit.lp(top = 8)); staggered.add(strip)
        }
        targets.add(panel to { _, _ ->
            val i = dragged ?: return@to null
            if (i.isReminder) { page.say("Un recordatorio necesita hora para sonar."); null }
            else Change("schedule", Change.TASK, i.id, mapOf("day" to cur, "time" to null))
        })
        // vencidos de días anteriores: franja rosa; tocarla lleva a Recordatorios
        if (cur == today) {
            val od = s.items.filter { it.isReminder && it.occurrence == 0 && Agenda.isOver(it, nowKey()) && it.day != cur }
            if (od.isNotEmpty()) {
                val strip = kit.row().apply {
                    background = kit.surface(12, Palette.tint(Palette.rose, 0.3f))
                    setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10)); minimumHeight = kit.dp(48)
                    addView(kit.text("Vencido", 12f, Palette.ink, bold = true).apply { setPadding(0, 0, kit.dp(8), 0) })
                    addView(kit.text(od[0].title + if (od.size > 1) " y ${od.size - 1} más" else "", 14f, Palette.ink, lines = 1), kit.lp(0, weight = 1f))
                    addView(kit.text("Ver ›", 13f, Palette.ink, bold = true))
                    isClickable = true; contentDescription = "Ver recordatorios vencidos"
                    setOnClickListener { page.select(AgendaPage.Tab.REMINDERS, fromUser = true) }
                }
                column.addView(strip, kit.lp(top = 8)); staggered.add(strip)
            }
        }
        val (rs, re) = if (full) 0 to 1440 else Agenda.dayRange(on, cur == today, nowMin)
        val height = if (full) kit.dp(48) * 24 else maxOf(kit.dp(380), (act.resources.displayMetrics.heightPixels * 0.52f).toInt())
        val line = Timeline(act, kit, rs, re, if (cur == today) nowMin else -1)
        val timed = Agenda.layout(on.filter { it.time != null })
        line.events = timed.map { p -> p to eventView(p, timed.size) }
        if (timed.isEmpty()) line.emptyText = "Nada programado a una hora"
        column.addView(line, kit.lp(h = height, top = 8)); staggered.add(line)
        targets.add(line to { _, y ->
            val i = dragged ?: return@to null
            val r = Rect(); line.getGlobalVisibleRect(r)
            val loc = IntArray(2); line.getLocationOnScreen(loc)
            val m = Agenda.snap((y - loc[1]) / line.height.toFloat(), rs, re)
            Change(if (i.isReminder) "reschedule" else "schedule", Change.kindOf(i), i.id,
                   mapOf("day" to cur, "time" to Agenda.hm(m), "dur" to (if (i.dur > 0) i.dur else 30)))
        })
        line.onGuide = { y -> Agenda.snap(y, rs, re) }
        if (full && cur == today) view.post {
            val y = (line.top + nowMin / 1440f * height - kit.dp(160)).toInt().coerceAtLeast(0)
            (view as ScrollView).let { if (kit.still) it.scrollTo(0, y) else it.smoothScrollTo(0, y) }
        }
    }

    private fun eventView(p: Agenda.Placed, total: Int): View {
        val i = p.item
        val tone = Agenda.lookOf(i, nowKey())
        val narrow = p.lanes > 1
        return kit.row().apply {
            tag = i.key
            gravity = Gravity.TOP
            background = kit.tinted(tone, 10)
            setPadding(kit.dp(6), kit.dp(4), kit.dp(6), kit.dp(2))
            addView(kit.stripe(kit.color(tone)).apply { layoutParams = LinearLayout.LayoutParams(kit.dp(4), ViewGroup.LayoutParams.MATCH_PARENT).apply { rightMargin = kit.dp(6) } })
            addView(kit.column().apply {
                if (!narrow) addView(kit.text(i.time.orEmpty(), 12f, Palette.mist).apply { tag = "time" })
                addView(kit.text(i.title, 13f, Palette.ink, bold = true, lines = 2).apply { tag = "title"; if (i.isDone) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG })
            }, kit.lp(0, weight = 1f))
            if (i.isDone) alpha = .6f
            contentDescription = (if (i.isEvent) "Cita: " else "") + "${i.title}, ${Agenda.range(i)}" + (if (tone == Tone.OVERDUE) ", vencido" else "") +
                (if (i.isDone) ", hecho" else "") + if (i.isEvent) ". Toca para ver el detalle." else ". Toca para moverlo."
            hookItem(this, i)
        }
    }

    // ---------------------------------------------------------------- semana

    private fun week(today: String) {
        val s = AgendaStore.state
        val monday = Agenda.mondayOf(cur)
        val grid = kit.row().apply { gravity = Gravity.TOP }
        val evs = events(monday, 7)
        for (k in 0 until 7) {
            val d = Agenda.add(monday, k)
            val list = Agenda.itemsOn(s.items + evs, d)
            val col = kit.column().apply {
                background = if (d == today) kit.surface(12, Palette.tint(Palette.lilac, 0.16f)) else null
                setPadding(kit.dp(2), kit.dp(2), kit.dp(2), kit.dp(6))
                minimumHeight = kit.dp(260)
                addView(kit.column().apply {
                    gravity = Gravity.CENTER_HORIZONTAL; minimumHeight = kit.dp(48)
                    addView(kit.text("LMMJVSD"[k].toString(), 12f, Palette.mist).apply { gravity = Gravity.CENTER })
                    addView(kit.text(Agenda.date(d).dayOfMonth.toString(), 16f, Palette.ink, bold = d == today).apply { gravity = Gravity.CENTER })
                    isClickable = true; contentDescription = Agenda.longDate(d) + ", ${list.size} actividades"
                    setOnClickListener { cur = d; mode = "day"; render(true); stagger() }
                })
                list.take(4).forEach { i -> addView(weekCard(i), kit.lp(top = 4)) }
                if (list.size > 4) addView(kit.text("+${list.size - 4}", 12f, Palette.lilacInk, bold = true).apply {
                    gravity = Gravity.CENTER; minHeight = kit.dp(48); isClickable = true; contentDescription = "${list.size - 4} más el ${Agenda.longDate(d)}"
                    setOnClickListener { cur = d; mode = "day"; render(true) }
                })
            }
            grid.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = kit.dp(2) })
            targets.add(col to { _, _ ->
                val i = dragged ?: return@to null
                if (i.day == d) null else Change(if (i.isReminder) "reschedule" else "schedule", Change.kindOf(i), i.id, mapOf("day" to d, "time" to i.time))
            })
            staggered.add(col)
        }
        column.addView(grid, kit.lp(top = 8))
        column.addView(kit.text("Mantén una tarjeta para ver el detalle. Si la mueves, la pasas a otro día o a la papelera.", 12f, Palette.mist)
            .apply { setPadding(kit.dp(4), kit.dp(10), 0, 0) })
    }

    private fun weekCard(i: Item): View {
        val tone = Agenda.lookOf(i, nowKey())
        return kit.text(i.title, 12f, Palette.ink, lines = 2).apply {
            tag = i.key
            background = kit.tinted(tone, 8)
            setPadding(kit.dp(4), kit.dp(6), kit.dp(2), kit.dp(6))
            minHeight = kit.dp(48); gravity = Gravity.CENTER_VERTICAL
            if (i.isDone) { paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG; alpha = .6f }
            contentDescription = (if (i.isEvent) "Cita: " else "") + "${i.title}, ${Agenda.range(i)}" + if (i.isEvent) ". Toca para ver el detalle." else ". Toca para moverlo."
            hookItem(this, i)
        }
    }

    // ---------------------------------------------------------------- mes

    private fun month(today: String) {
        val s = AgendaStore.state
        val first = Agenda.date(cur).withDayOfMonth(1)
        val n = first.lengthOfMonth()
        val lead = first.dayOfWeek.value - 1
        val grid = kit.column().apply { background = kit.surface(16); setPadding(kit.dp(4), kit.dp(6), kit.dp(4), kit.dp(6)) }
        grid.addView(kit.row().apply {
            "LMMJVSD".forEach { addView(kit.text(it.toString(), 12f, Palette.mist).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
        })
        var day = 1 - lead
        val agenda = kit.column()
        while (day <= n) {
            val week = kit.row()
            for (k in 0 until 7) {
                val d = day++
                if (d < 1 || d > n) { week.addView(View(act), LinearLayout.LayoutParams(0, kit.dp(52), 1f)); continue }
                val date = first.withDayOfMonth(d).toString()
                week.addView(monthCell(date, today, s, agenda), LinearLayout.LayoutParams(0, kit.dp(52), 1f))
            }
            grid.addView(week)
        }
        column.addView(grid, kit.lp(top = 8)); staggered.add(grid)
        // «Sin fecha»: chips que se arrastran a un día
        val noDate = s.items.filter { it.day == null && !it.isDone }
        val panel = panel("Sin fecha", noDate.size, noDateOpen, "Mantén uno y suéltalo en un día del calendario.", chipsRow(noDate, "Todo tiene fecha."), null) { noDateOpen = it }
        column.addView(panel, kit.lp(top = 10)); staggered.add(panel)
        // cronograma del mes
        agenda.addView(kit.groupHead("Cronograma de ${Agenda.monthName(first.monthValue)}"))
        var any = false
        for (d in 1..n) {
            val date = first.withDayOfMonth(d).toString()
            val l = Agenda.itemsOn(s.items, date)
            if (l.isEmpty()) continue
            any = true
            agenda.addView(kit.column().apply {
                tag = "g$date"
                background = if (date == today) kit.surface(12, Palette.tint(Palette.lilac, 0.12f)) else null
                setPadding(kit.dp(6), kit.dp(4), kit.dp(6), kit.dp(6))
                addView(kit.row().apply {
                    minimumHeight = kit.dp(44)
                    addView(kit.text((if (date == today) "Hoy · " else "") + Agenda.shortDate(date), 14f, Palette.ink, bold = true), kit.lp(0, weight = 1f))
                    addView(kit.text("${l.size} ${if (l.size == 1) "cosa" else "cosas"} ›", 12f, Palette.mist))
                    isClickable = true; contentDescription = "${Agenda.longDate(date)}, ${l.size} actividades. Abrir el día"
                    setOnClickListener { cur = date; mode = "day"; render(true); stagger() }
                })
                l.forEach { i ->
                    val tone = Agenda.lookOf(i, nowKey())
                    addView(kit.row().apply {
                        setPadding(0, kit.dp(3), 0, kit.dp(3))
                        addView(kit.text(i.time ?: "Sin hora", 12f, Palette.mist).apply { minWidth = kit.dp(64) })
                        addView(kit.stripe(kit.color(tone)).apply { layoutParams = LinearLayout.LayoutParams(kit.dp(4), kit.dp(18)).apply { rightMargin = kit.dp(8) } })
                        addView(kit.text(i.title, 14f, Palette.ink, lines = 1).apply { if (i.isDone) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG }, kit.lp(0, weight = 1f))
                    })
                }
            }, kit.lp(top = 6))
        }
        if (!any) agenda.addView(empty("Nada este mes."))
        column.addView(agenda, kit.lp(top = 6)); staggered.add(agenda)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun monthCell(date: String, today: String, s: AgendaState, agenda: LinearLayout): View {
        val l = Agenda.itemsOn(s.items, date)
        val late = l.any { Agenda.isOver(it, nowKey()) }
        val cell = kit.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, kit.dp(6), 0, 0)
            background = when {
                date == today -> kit.surface(12, Palette.lilac)
                date == cur -> kit.surface(12, Palette.tint(Palette.mint, 0.3f))
                late -> kit.surface(12, Palette.tint(Palette.rose, 0.3f))
                else -> null
            }
            addView(kit.text(Agenda.date(date).dayOfMonth.toString(), 14f, if (date == today) Palette.onAccent else Palette.ink, bold = date == today).apply { gravity = Gravity.CENTER })
            addView(Dots(act, kit, l.take(3).map { kit.color(Agenda.lookOf(it, nowKey())) }))
            contentDescription = "${Agenda.longDate(date)}, ${l.size} actividades"
            isClickable = true
            setOnClickListener { cur = date; mode = "day"; render(true); stagger() }
        }
        // mantener un día: el cronograma sube hasta ese día y atenúa los demás; al soltar regresa
        Hold(kit, 420, onHold = { v ->
            val g = agenda.findViewWithTag<View>("g$date")
            if (g == null) { page.float(card("Nada este día", Agenda.longDate(date)), v); return@Hold }
            peekFrom = view.scrollY
            for (k in 0 until agenda.childCount) agenda.getChildAt(k).let { if (it.tag != null && it !== g) it.animate().alpha(.35f).setDuration(160).start() }
            (agenda.top + g.top - kit.dp(110)).coerceAtLeast(0).let { y -> (view as ScrollView).let { if (kit.still) it.scrollTo(0, y) else it.smoothScrollTo(0, y) } }
        }, onRelease = {
            page.unfloat()
            if (peekFrom >= 0) {
                for (k in 0 until agenda.childCount) agenda.getChildAt(k).animate().alpha(1f).setDuration(160).start()
                (view as ScrollView).let { if (kit.still) it.scrollTo(0, peekFrom) else it.smoothScrollTo(0, peekFrom) }; peekFrom = -1
            }
        }).attach(cell)
        targets.add(cell to { _, _ ->
            val i = dragged ?: return@to null
            if (i.day == date) null else Change(if (i.isReminder) "reschedule" else "schedule", Change.kindOf(i), i.id,
                                               mapOf("day" to date, "time" to (i.time ?: if (i.isReminder) "09:00" else null)))
        })
        return cell
    }

    // ---------------------------------------------------------------- piezas

    private fun panel(title: String, count: Int, open: Boolean, hint: String, body: View, extra: View?, onToggle: (Boolean) -> Unit): View {
        val inner = kit.column().apply {
            visibility = if (open) View.VISIBLE else View.GONE
            setPadding(kit.dp(4), 0, kit.dp(4), kit.dp(8))
            addView(kit.text(hint, 12f, Palette.mist))
            addView(body, kit.lp(top = 6))
        }
        val head = kit.row().apply {
            minimumHeight = kit.dp(48)
            addView(kit.text("$title · $count", 14f, Palette.ink, bold = true), kit.lp(0, weight = 1f))
            addView(kit.text(if (open) "⌄" else "›", 18f, Palette.mist).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; setPadding(kit.dp(8), 0, kit.dp(8), 0) })
            isClickable = true
            contentDescription = "$title, $count. ${if (open) "Plegar" else "Desplegar"}"
        }
        var state = open
        head.setOnClickListener { state = !state; onToggle(state); kit.expand(inner, state); head.contentDescription = "$title, $count. ${if (state) "Plegar" else "Desplegar"}"
            ((head.getChildAt(1)) as TextView).text = if (state) "⌄" else "›" }
        return kit.column().apply {
            background = kit.surface(14, Palette.tint(Palette.lilac, 0.08f))
            setPadding(kit.dp(10), 0, kit.dp(6), 0)
            addView(kit.row().apply { addView(head, kit.lp(0, weight = 1f)); extra?.let { addView(it) } })
            addView(inner)
        }
    }

    private fun chipsRow(items: List<Item>, none: String): View {
        if (items.isEmpty()) return kit.text(none, 13f, Palette.mist)
        val wrap = kit.column()
        var line: LinearLayout? = null; var used = 0
        val max = act.resources.displayMetrics.widthPixels - kit.dp(80)
        items.forEach { i ->
            val chip = kit.text(i.title, 13f, Palette.ink, lines = 1).apply {
                tag = i.key
                background = kit.tinted(Agenda.lookOf(i, nowKey()), 12)
                setPadding(kit.dp(12), 0, kit.dp(12), 0); minHeight = kit.dp(48); gravity = Gravity.CENTER_VERTICAL
                maxWidth = max
                contentDescription = "${i.title}. Toca para moverlo."
                hookItem(this, i)
            }
            chip.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val w = minOf(chip.measuredWidth, max) + kit.dp(6)
            if (line == null || used + w > max) { line = kit.row().also { wrap.addView(it, kit.lp(top = 6)) }; used = 0 }
            line!!.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = kit.dp(6) })
            used += w
        }
        return wrap
    }

    private fun card(title: String, sub: String, kind: String = "", note: String = "") = kit.column().apply {
        background = kit.surface(16); elevation = kit.dp(8).toFloat()
        setPadding(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(12))
        addView(kit.text(title, 16f, Palette.ink, bold = true, lines = 2))
        addView(kit.text(sub, 13f, Palette.mist))
        if (kind.isNotEmpty()) addView(kit.text(kind, 12f, Palette.ink, bold = true).apply { setPadding(0, kit.dp(6), 0, 0) })
        if (note.isNotEmpty()) addView(kit.text(note, 13f, Palette.ink).apply { setPadding(0, kit.dp(6), 0, 0) })
        contentDescription = listOf(title, sub, kind, note).filter { it.isNotEmpty() }.joinToString(". ")
    }

    /** Toque: «Mover a…». Mantener: detalle; mantener y mover: arrastrar. TalkBack: acciones con nombre. */
    private fun hookItem(v: View, i: Item) {
        v.isClickable = true
        if (i.isEvent) {   // 0.26: una cita del teléfono solo se ve; se cambia en su calendario o pidiéndoselo a Aurora
            v.setOnClickListener { page.sheet(i.title, kit.text(Agenda.longDate(i.day ?: cur) + " · " + Agenda.range(i).let { r -> if (i.time == null) "Todo el día" else r } +
                                                             (if (i.note.isNotBlank()) ". ${i.note}" else "") + ". Es del calendario del teléfono.", 14f, Palette.mist), v) }
            return
        }
        v.setOnClickListener { page.moveSheet(i, v) }
        Hold(kit, 420,
             onHold = { anchor ->
                 val tone = Agenda.lookOf(i, nowKey())
                 val kind = when (tone) { Tone.OVERDUE -> "Vencido sin hacer"; Tone.REMINDER -> "Recordatorio"; Tone.TASK -> "Pendiente"; Tone.EVENT -> "Cita" } + if (i.isDone) " · Hecho" else ""
                 page.float(card(i.title, (i.day?.let { Agenda.longDate(it) + " · " } ?: "") + Agenda.range(i), kind, i.note), anchor)
             },
             onRelease = { page.unfloat() },
             onDrag = { view, x, y -> dragged = i; view.alpha = .35f; page.startDrag(i, targets, x, y) },
             onMove = { x, y -> page.moveDrag(x, y) },
             onDrop = { x, y, ok -> v.alpha = 1f; page.endDrag(i, x, y, ok); dragged = null }).attach(v)
        v.accessAction(R_MOVE, "Mover a…") { page.moveSheet(i, v) }
    }

    companion object { val R_MOVE = View.generateViewId() }
}

/** La línea de tiempo del Día: horas, eventos en carriles y la línea roja de «ahora». */
@SuppressLint("ViewConstructor")
class Timeline(ctx: Context, private val kit: Kit, private val start: Int, private val end: Int, private val now: Int) : FrameLayout(ctx) {
    var events: List<Pair<Agenda.Placed, View>> = emptyList()
        set(v) { field = v; removeAllViews(); v.forEach { addView(it.second) }; requestLayout() }
    var emptyText: String? = null
    var onGuide: ((Float) -> Int)? = null
    private var guide = -1   // minuto donde caería lo que arrastras (-1: nada)

    /** Guía con la hora mientras arrastras encima ([screenY] en la pantalla; null la quita). */
    fun guideAt(screenY: Float?) {
        val g = if (screenY == null) -1 else IntArray(2).let { getLocationOnScreen(it); onGuide?.invoke((screenY - it[1]) / height.toFloat()) ?: -1 }
        if (g != guide) { guide = g; invalidate() }
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = kit.dp(1).toFloat() }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 12f, ctx.resources.displayMetrics)
        fontFeatureSettings = "tnum"
    }
    private val nowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = kit.dp(2).toFloat() }
    private val gutter = kit.dp(48)

    init {
        setWillNotDraw(false)
        background = kit.surface(16)
        contentDescription = "Línea de tiempo del día"
    }

    private fun y(m: Int) = (m - start) / (end - start).toFloat() * height

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l - gutter - kit.dp(6)
        events.forEach { (p, v) ->
            val i = p.item
            val top = y(Agenda.mins(i.time!!)).toInt()
            val h = (maxOf(i.minutes, 30) / (end - start).toFloat() * height).toInt() - kit.dp(2)
            val left = gutter + w * p.lane / p.lanes
            val width = w / p.lanes - kit.dp(4)
            fit(v, i, h)
            v.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(maxOf(h, kit.dp(22)), MeasureSpec.EXACTLY))
            v.layout(left, top, left + width, top + maxOf(h, kit.dp(22)))
        }
    }

    /**
     * 0.24.2: en un bloque bajo (citas de 30 a 60 min) la hora ocupaba la única línea y el título quedaba fuera; ahora, si no
     * caben dos líneas, va una sola con «hora · título». Se decide antes de medir y solo se toca lo que cambia (cambiar el
     * texto pide otra medida).
     */
    private fun fit(v: View, i: Item, h: Int) {
        val title = v.findViewWithTag<View>("title") as? TextView ?: return
        val time = v.findViewWithTag<View>("time") as? TextView
        val short = h < kit.dp(40)
        val text = if (short && time != null) "${i.time.orEmpty()} · ${i.title}" else i.title
        if (title.text.toString() != text) title.text = text
        val lines = if (h < kit.dp(46)) 1 else 2   // menos de 46 dp: una sola línea
        if (title.maxLines != lines) title.maxLines = lines
        val shown = if (short) View.GONE else View.VISIBLE
        if (time != null && time.visibility != shown) time.visibility = shown
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        line.color = Palette.alpha(Palette.ink, 22)
        label.color = Palette.mist
        var h = (start + 59) / 60
        while (h * 60 < end) {
            val yy = y(h * 60)
            if (h * 60 != start) c.drawLine(gutter.toFloat() - kit.dp(4), yy, width.toFloat() - kit.dp(6), yy, line)
            c.drawText("$h:00", kit.dp(8).toFloat(), yy + kit.dp(4), label)
            h++
        }
        emptyText?.let {
            label.textAlign = Paint.Align.CENTER
            c.drawText(it, (gutter + width) / 2f, height / 2f, label)
            label.textAlign = Paint.Align.LEFT
        }
        if (guide >= 0) {
            val top = y(guide); val bottom = y(minOf(guide + 30, end))
            nowPaint.color = Palette.alpha(Palette.lilac, 70)
            c.drawRect(gutter.toFloat(), top, width.toFloat() - kit.dp(6), bottom, nowPaint)
            label.color = Palette.lilacInk
            c.drawText(Agenda.hm(guide), gutter.toFloat() + kit.dp(6), top + kit.dp(13), label)
        }
        if (now in start..end) {
            nowPaint.color = Palette.badText
            val yy = y(now)
            c.drawLine(gutter.toFloat() - kit.dp(6), yy, width.toFloat() - kit.dp(6), yy, nowPaint)
            c.drawCircle(gutter.toFloat() - kit.dp(6), yy, kit.dp(4).toFloat(), nowPaint)
        }
    }
}

/** Hasta 3 puntos de color de un día del mes. */
@SuppressLint("ViewConstructor")
class Dots(ctx: Context, private val kit: Kit, private val colors: List<Int>) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(kit.dp(30), kit.dp(10))
    override fun onDraw(c: Canvas) {
        val r = kit.dp(3).toFloat(); val gap = kit.dp(8).toFloat()
        val x0 = width / 2f - (colors.size - 1) * gap / 2
        colors.forEachIndexed { i, col -> p.color = col; c.drawCircle(x0 + i * gap, height / 2f, r, p) }
    }
}
