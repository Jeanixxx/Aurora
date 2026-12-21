package com.aurora

import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * Pendientes (0.24): Lista (anillo del día, filtros, «Mis 3 de hoy», atrasados, para hoy, próximos, sin fecha y hechos de
 * 7 días) y Tablero (por hacer, en curso con límite de 3, hecho). En el tablero se mantiene una tarjeta para levantarla y
 * arrastrarla; un toque abre «Mover a…», y los botones de arriba saltan de columna (todo se puede sin arrastrar).
 */
class TasksTab(page: AgendaPage) : AgendaTab(page) {
    private var board = false
    private var filter = Agenda.Filter.ALL
    private var expanded: String? = null
    private var doneOpen = false
    private var col = 0
    private var ringPlayed = false
    private var filterScroll = 0
    private var lanes: android.widget.HorizontalScrollView? = null
    private var doneColOpen = false   // 0.26: la columna «Hecho» del tablero empieza plegada (una tarjeta tachada no parece pendiente)

    /** El filtro «Compras» está a la vista: lo que se cree con + va a la lista de compras. */
    val shopping get() = !board && filter == Agenda.Filter.BUY

    fun setMode(board: Boolean) { if (this.board != board) { this.board = board; expanded = null } }
    fun setFilter(f: String) { filter = when (f) { "today" -> Agenda.Filter.TODAY; "next" -> Agenda.Filter.NEXT; "none" -> Agenda.Filter.NONE; "compras" -> Agenda.Filter.BUY; else -> Agenda.Filter.ALL } }

    override fun subtitle(): String {
        val open = AgendaStore.state.tasks().count { it.status != Item.Status.DONE }
        return (if (board) "Tus pendientes por columna · " else "Lo que falta por hacer · ") + open
    }

    override fun render(entering: Boolean) {
        staggered.clear()
        column.removeAllViews()
        column.addView(kit.segmented(listOf("Lista", "Tablero"), if (board) 1 else 0) { i ->
            board = i == 1; expanded = null; page.lastTouch = System.currentTimeMillis(); render(true); page.refreshTitle(); stagger()
        }, kit.lp(top = 4))
        repeated()
        if (board) board() else list(entering)
    }

    // ---------------------------------------------------------------- 0.26: cosas apuntadas dos veces

    /** Si el hub encontró pares que parecen la misma cosa, un aviso arriba para revisarlos (tú eliges; nada se borra solo). */
    private fun repeated() {
        val pairs = AgendaStore.pairs
        if (pairs.isEmpty()) return
        val n = pairs.size
        val bar = kit.row().apply {
            background = kit.surface(12, Palette.tint(Palette.peach, 0.40f))
            setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10)); minimumHeight = kit.dp(48)
            addView(kit.text(if (n == 1) "1 cosa parece apuntada dos veces" else "$n cosas parecen apuntadas dos veces", 14f, Palette.ink), kit.lp(0, weight = 1f))
            addView(kit.text("Revisar ›", 13f, Palette.ink, bold = true))
            isClickable = true
            contentDescription = "Revisar cosas apuntadas dos veces: $n"
            kit.press(this)
            setOnClickListener { review() }
        }
        column.addView(bar, kit.lp(top = 10)); staggered.add(bar)
    }

    private fun review() {
        val body = kit.column()
        body.addView(kit.text("Elige con cuál te quedas: la otra se borra. Si un pendiente se queda en lugar de un recordatorio, toma su día y hora.",
                              13f, Palette.mist).apply { setLineSpacing(0f, 1.15f) })
        AgendaStore.pairs.take(10).forEach { p ->
            val box = kit.column().apply { background = kit.surface(12, Palette.tint(Palette.lilac, 0.08f)); setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10)) }
            fun side(d: DupSide) {
                box.addView(kit.row().apply {
                    addView(kit.text(d.said.replaceFirstChar { it.uppercase() }, 14f, Palette.ink, lines = 3), kit.lp(0, weight = 1f))
                    addView(kit.action("Quedarme") { resolve(p, d) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = kit.dp(8) })
                }, kit.lp(top = 6))
            }
            side(p.a); side(p.b)
            box.addView(kit.action("Son distintas, déjalas") { resolve(p, null) }, kit.lp(top = 8))
            body.addView(box, kit.lp(top = 10))
        }
        page.sheet("¿Cuál se queda?", body)
    }

    private fun resolve(p: DupPair, keep: DupSide?) {
        page.closeSheet()
        AgendaStore.resolve(p, keep) { error ->
            page.say(error ?: if (keep == null) "Listo: quedan las dos" else "Listo: me quedé con una y borré la otra")
            if (error == null && AgendaStore.pairs.isNotEmpty()) review()
        }
    }

    // ---------------------------------------------------------------- lista

    private fun list(entering: Boolean) {
        val s = AgendaStore.state
        val today = AgendaStore.today()
        val v = Agenda.taskView(s.items, today)
        val ring = kit.row().apply {
            setPadding(kit.dp(4), kit.dp(12), 0, kit.dp(4))
            val r = RingView(act, kit)
            r.set(if (v.todayTotal == 0) 0f else v.todayDone / v.todayTotal.toFloat(), animate = entering && !ringPlayed)
            if (entering) ringPlayed = true
            addView(r)
            addView(kit.column().apply {
                setPadding(kit.dp(12), 0, 0, 0)
                addView(kit.text(if (v.todayTotal == 0) "Nada para hoy" else "${v.todayDone} de ${v.todayTotal} hechos hoy", 16f, Palette.ink, bold = true))
                addView(kit.text("${v.counts[Agenda.Filter.NONE]} sin fecha · ${v.counts[Agenda.Filter.NEXT]} próximos", 13f, Palette.mist))
            })
            contentDescription = if (v.todayTotal == 0) "Nada para hoy" else "${v.todayDone} de ${v.todayTotal} hechos hoy"
        }
        column.addView(ring); staggered.add(ring)
        val filters = kit.row().apply {
            Agenda.Filter.values().forEach { f ->
                addView(kit.chip("${f.label} ${v.counts[f]}", f == filter) { filter = f; expanded = null; render(false); page.refreshTitle() },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = kit.dp(6) })
            }
        }
        // la fila de filtros conserva su desplazamiento al tocar uno (antes volvía al inicio)
        column.addView(sideScroller().apply {
            addView(filters)
            post { scrollTo(filterScroll, 0) }
            setOnScrollChangeListener { _, x, _, _, _ -> filterScroll = x }
        }, kit.lp(top = 8)); staggered.add(filters)
        if (filter == Agenda.Filter.ALL || filter == Agenda.Filter.TODAY) {
            column.addView(kit.groupHead("Mis 3 de hoy · ${v.tops.size}/${Agenda.TOP}", color = Palette.ink).also { staggered.add(it) })
            v.tops.forEach { column.addView(row(it, today)) }
            repeat(Agenda.TOP - v.tops.size) {
                column.addView(kit.action("Elige una prioridad") { pick() }.apply {
                    background = kit.surface(12, Palette.tint(Palette.lilac, 0.10f)); setTextColor(Palette.mist)
                }, kit.lp(top = 8))
            }
        }
        fun sec(t: String, l: List<Item>, color: Int = Palette.mist) {
            if (l.isEmpty()) return
            column.addView(kit.groupHead(t, l.size, color).also { staggered.add(it) })
            l.forEach { column.addView(row(it, today).also { r -> staggered.add(r) }) }
        }
        if (filter == Agenda.Filter.ALL || filter == Agenda.Filter.TODAY) { sec("Atrasados", v.late, Palette.badText); sec("Para hoy", v.today) }
        if (filter == Agenda.Filter.ALL || filter == Agenda.Filter.NEXT) sec("Próximos", v.next)
        if (filter == Agenda.Filter.ALL || filter == Agenda.Filter.NONE) sec("Sin fecha", v.noDate)
        if (filter == Agenda.Filter.BUY) {
            sec("Compras", v.shopping)
            if (v.shopping.isEmpty()) column.addView(empty("Tu lista de compras está vacía. Dime «agrega espuma para colchón a compras» o toca + con este filtro."))
        }
        if (filter == Agenda.Filter.NEXT && v.next.isEmpty()) column.addView(empty("No hay pendientes con fecha próxima."))
        if (filter == Agenda.Filter.NONE && v.noDate.isEmpty()) column.addView(empty("Todo tiene fecha."))
        if (s.tasks().isEmpty()) column.addView(empty(if (s.loaded) "No hay pendientes. Dime «agrega a mis pendientes…» y aparecerá aquí." else "Aún no llegan tus pendientes del hub."))
        if (v.done.isNotEmpty()) {
            val chevron = kit.text(if (doneOpen) "⌄" else "›", 18f, Palette.mist).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
            val head = kit.row().apply {
                minimumHeight = kit.dp(48)
                addView(kit.text("Hechos · últimos 7 días · ${v.done.size}", 14f, Palette.mist, bold = true), kit.lp(0, weight = 1f))
                addView(chevron)
                isClickable = true
                contentDescription = "Hechos de los últimos 7 días, ${v.done.size}. ${if (doneOpen) "Plegar" else "Desplegar"}"
            }
            val box = kit.column().apply { visibility = if (doneOpen) View.VISIBLE else View.GONE }
            v.done.forEach { box.addView(row(it, today)) }
            // 0.24.1: se despliega con su animación (antes se rehacía todo en el mismo instante y no se veía)
            head.setOnClickListener {
                doneOpen = !doneOpen; kit.expand(box, doneOpen)
                chevron.text = if (doneOpen) "⌄" else "›"
                head.contentDescription = "Hechos de los últimos 7 días, ${v.done.size}. ${if (doneOpen) "Plegar" else "Desplegar"}"
            }
            column.addView(head, kit.lp(top = 14)); column.addView(box)
        }
    }

    private fun chips(i: Item, today: String) = buildList {
        if (i.status == Item.Status.DOING) add("En curso")
        if (i.status == Item.Status.DONE) add("Hecho " + Agenda.dayLabel((i.doneAt ?: today).take(10), today).lowercase())
        else if (i.day != null) add(Agenda.dayLabel(i.day, today) + (i.time?.let { " · $it" } ?: ""))
    }.joinToString(" · ")

    private fun row(i: Item, today: String): View {
        val done = i.status == Item.Status.DONE
        val check = CheckView(act, kit).apply {
            set(done, false); tag = "check"
            contentDescription = (if (done) "Reabrir: " else "Marcar hecho: ") + i.title
            isClickable = true
            setOnClickListener { toggleDone(i, this) }
        }
        val label = chips(i, today)
        val late = i.day != null && i.day < today && !done
        val text = kit.column().apply {
            addView(kit.text(i.title, 15f, Palette.ink, lines = 3).apply { if (done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG })
            if (label.isNotEmpty()) addView(kit.text(label + if (late) " · atrasado" else "", 12f, if (late) Palette.badText else Palette.mist))
            minimumHeight = kit.dp(48); gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            contentDescription = "${i.title}${if (label.isNotEmpty()) ", $label" else ""}. Toca para ver acciones."
            setOnClickListener { toggle(i.key) }
        }
        val head = kit.row().apply {
            background = kit.surface(12)
            setPadding(0, kit.dp(2), kit.dp(12), kit.dp(2))
            addView(kit.stripe(Palette.mint).apply { layoutParams = LinearLayout.LayoutParams(kit.dp(4), kit.dp(36)).apply { leftMargin = kit.dp(6) } })
            addView(check)
            addView(text, kit.lp(0, weight = 1f))
            if (done) alpha = 0.7f
        }
        kit.press(text, target = head)   // tocar el texto hunde la fila entera, como las notas
        val acts = kit.row().apply {
            setPadding(kit.dp(4), kit.dp(8), 0, kit.dp(4)); tag = "acts"
            visibility = if (expanded == i.key) View.VISIBLE else View.GONE
        }
        val history = kit.action("Historial") { expanded = null; page.history(Change.TASK, i.id, i.title) }
        val buttons = if (done) listOf(kit.action("Reabrir") { status(i, "todo") }, kit.action("Borrar", bad = true) { page.remove(i) }, history)
        else listOf(
            if (i.status == Item.Status.DOING) kit.action("Por hacer") { status(i, "todo") } else kit.action("En curso", main = true) { status(i, "doing") },
            kit.action(if (i.top) "Quitar de mis 3" else "Mis 3") { top(i) },
            kit.action("Hoy") { day(i, today) }, kit.action("Mañana") { day(i, Agenda.add(today, 1)) },
            kit.action("Sin fecha") { day(i, null) }, kit.action("Borrar", bad = true) { page.remove(i) }, history)
        // de tres en tres: siete botones no caben en un renglón
        acts.orientation = LinearLayout.VERTICAL
        buttons.chunked(3).forEachIndexed { n, three ->
            val line = kit.row()
            three.forEach { b -> line.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = kit.dp(6) }) }
            repeat(3 - three.size) { line.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f).apply { rightMargin = kit.dp(6) }) }
            acts.addView(line, kit.lp(top = if (n == 0) 0 else 6))
        }
        text.accessAction(R_DONE, if (done) "Reabrir" else "Marcar hecho") { toggleDone(i, check) }
        return kit.column().apply { tag = i.key; addView(head); addView(acts); layoutParams = kit.lp(top = 8) }
    }

    private fun toggle(key: String) {
        val was = expanded
        expanded = if (was == key) null else key
        listOfNotNull(was, expanded).forEach { k -> find(k)?.findViewWithTag<View>("acts")?.let { kit.expand(it, k == expanded) } }
    }

    /** La casilla se dibuja, la fila baja a 45 % y 8 dp a la derecha, y luego se recoloca (420 ms). */
    private fun toggleDone(i: Item, check: CheckView) {
        if (i.status == Item.Status.DONE) { status(i, "todo"); return }
        if (check.checked) return   // ya se está marcando: un segundo toque no manda otro cambio
        check.set(true, true)
        val rowView = find(i.key)
        if (!kit.still && rowView != null) rowView.animate().alpha(.45f).translationX(kit.dp(8).toFloat()).setStartDelay(0).setDuration(260).setInterpolator(kit.ease).start()
        kit.buzz()
        check.postDelayed({ status(i, "done") }, if (kit.still) 0 else 420)
    }

    private fun status(i: Item, s: String) {
        expanded = null
        page.change(Change("status", Change.TASK, i.id, mapOf("status" to s)),
                    when (s) { "done" -> "Hecho: ${i.title}"; "doing" -> "En curso: ${i.title}"; else -> if (i.status == Item.Status.DONE) "Reabierto: ${i.title}" else "Por hacer: ${i.title}" })
        if (s != "done") page.playKey(i.key)
    }

    private fun top(i: Item) {
        expanded = null
        page.change(Change("top", Change.TASK, i.id, mapOf("on" to !i.top)), if (!i.top) "Entró a tus 3 de hoy" else "Salió de tus 3 de hoy")
        page.playKey(i.key)
    }

    private fun day(i: Item, d: String?) {
        expanded = null
        page.change(Change("schedule", Change.TASK, i.id, mapOf("day" to d, "time" to if (d == null) null else i.time)),
                    when (d) { null -> "Quedó sin fecha"; AgendaStore.today() -> "Para hoy"; else -> "Para mañana" })
        page.playKey(i.key)
    }

    /** «Elige una prioridad»: los pendientes abiertos que aún no están en tus 3. */
    private fun pick() {
        val open = AgendaStore.state.tasks().filter { it.status != Item.Status.DONE && !it.top }.take(8)
        val body = kit.column()
        if (open.isEmpty()) body.addView(kit.text("No hay más pendientes abiertos.", 14f, Palette.mist))
        open.forEach { t -> body.addView(kit.action(t.title) { page.closeSheet(); top(t) }, kit.lp(top = 8)) }
        page.sheet("Elige una prioridad", body)
    }

    // ---------------------------------------------------------------- tablero

    private val cols = listOf(Item.Status.TODO to "Por hacer", Item.Status.DOING to "En curso", Item.Status.DONE to "Hecho")

    private fun board() {
        val s = AgendaStore.state
        val today = AgendaStore.today()
        val width = (act.resources.displayMetrics.widthPixels * 0.72f).toInt()
        val scroller = sideScroller()
        lanes = scroller
        val jump = kit.row()
        val labels = cols.map { (st, name) -> "$name · ${Agenda.column(s.items, st).size}" }
        fun paintJump(c: Int) { for (k in 0 until jump.childCount) kit.paintChip(jump.getChildAt(k) as android.widget.TextView, labels[k], k == c) }
        cols.forEachIndexed { x, _ ->
            // 0.24.1: salta con desplazamiento suave, sin rehacer el tablero (antes el salto se perdía)
            jump.addView(kit.chip(labels[x], col == x) {
                col = x; paintJump(x)
                val to = x * (width + kit.dp(10))
                if (kit.still) scroller.scrollTo(to, 0) else scroller.smoothScrollTo(to, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = kit.dp(6) })
        }
        column.addView(jump, kit.lp(top = 10)); staggered.add(jump)
        val lanes = kit.row().apply { gravity = Gravity.TOP }
        val targets = mutableListOf<Pair<View, Item.Status>>()
        cols.forEach { (st, name) ->
            val l = Agenda.column(s.items, st)
            val c = kit.column().apply {
                background = kit.surface(16, Palette.tint(when (st) { Item.Status.TODO -> Palette.mist; Item.Status.DOING -> Palette.lilac; else -> Palette.mint }, 0.10f))
                setPadding(kit.dp(8), kit.dp(6), kit.dp(8), kit.dp(10))
                minimumHeight = kit.dp(240)
                val count = if (st == Item.Status.DOING) "${l.size}/${Agenda.WIP}" else "${l.size}"
                addView(kit.row().apply {
                    addView(kit.text(name + if (st == Item.Status.DONE) " · 7 días" else "", 14f, Palette.ink, bold = true), kit.lp(0, weight = 1f))
                    addView(kit.text(count, 13f, if (st == Item.Status.DOING && l.size >= Agenda.WIP) Palette.badText else Palette.mist, bold = true))
                    setPadding(kit.dp(4), kit.dp(6), kit.dp(4), kit.dp(6))
                    if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
                })
                if (l.isEmpty()) addView(kit.text("Suelta una tarjeta aquí", 13f, Palette.mist).apply { setPadding(kit.dp(6), kit.dp(16), 0, 0) })
                if (st == Item.Status.DONE && l.isNotEmpty() && !doneColOpen) {
                    // 0.26: plegada; se abre con un toque y se puede seguir soltando tarjetas aquí
                    addView(kit.action("Ver ${l.size} ${if (l.size == 1) "hecho" else "hechos"}") { doneColOpen = true; render(false) }, kit.lp(top = 8))
                } else l.forEach { addView(card(it, today, st)) }
                if (st == Item.Status.DONE && l.isNotEmpty() && doneColOpen)
                    addView(kit.action("Plegar") { doneColOpen = false; render(false) }, kit.lp(top = 8))
            }
            targets.add(c to st)
            lanes.addView(c, LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = kit.dp(10) })
        }
        boardTargets = targets
        scroller.addView(lanes)
        column.addView(scroller, kit.lp(top = 10)); staggered.add(scroller)
        scroller.post { scroller.scrollTo(col * (width + kit.dp(10)), 0) }
        scroller.setOnScrollChangeListener { _, x, _, _, _ ->
            val c = ((x + width / 2) / (width + kit.dp(10))).coerceIn(0, 2)
            if (c != col) { col = c; paintJump(c) }   // los botones de arriba siguen a las columnas al desplazar con el dedo
        }
        column.addView(kit.text("Mantén una tarjeta para levantarla y llévala a otra columna o a la papelera. Un toque la mueve sin arrastrar.", 12f, Palette.mist)
            .apply { setPadding(kit.dp(4), kit.dp(10), 0, 0) })
    }

    private var boardTargets: List<Pair<View, Item.Status>> = emptyList()

    /** Arrastrando una tarjeta cerca del borde izquierdo o derecho, las columnas se desplazan solas (y arriba o abajo, la lista). */
    override fun autoScroll(x: Float, y: Float): Boolean {
        val h = lanes
        if (board && h != null && h.isAttachedToWindow) {
            val r = android.graphics.Rect()
            if (h.getGlobalVisibleRect(r) && y >= r.top && y <= r.bottom) {
                val zone = kit.dp(48)
                val dx = when { x < r.left + zone -> -kit.dp(12); x > r.right - zone -> kit.dp(12); else -> 0 }
                if (dx != 0 && h.canScrollHorizontally(dx)) { h.scrollBy(dx, 0); return true }
            }
        }
        return super.autoScroll(x, y)
    }

    private fun card(i: Item, today: String, st: Item.Status): View {
        val label = chips(i, today).replace("En curso", "").trim(' ', '·')
        val c = kit.column().apply {
            tag = i.key
            background = kit.surface(12)
            setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10))
            minimumHeight = kit.dp(48)
            addView(kit.text(i.title, 14f, Palette.ink, lines = 3).apply { if (st == Item.Status.DONE) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG })
            if (label.isNotEmpty()) addView(kit.text(label, 12f, Palette.mist))
            isClickable = true
            contentDescription = "${i.title}. Toca para moverla."
            setOnClickListener { moveTo(i, this) }
        }
        Hold(kit, 260, onHold = { kit.pop(it) },
             onDrag = { v, x, y -> v.alpha = .35f; page.startDrag(i, boardTargets.map { (view, status) -> view to { _: Float, _: Float -> statusChange(i, status) } }, x, y) },
             onMove = { x, y -> page.moveDrag(x, y) },
             onDrop = { x, y, ok -> c.alpha = 1f; page.endDrag(i, x, y, ok) }).attach(c)
        c.accessAction(R_MOVE, "Mover a…") { moveTo(i, c) }
        c.layoutParams = kit.lp(top = 8)
        return c
    }

    private fun statusChange(i: Item, to: Item.Status): Change? {
        if (i.status == to) return null
        return Change("status", Change.TASK, i.id, mapOf("status" to when (to) { Item.Status.DOING -> "doing"; Item.Status.DONE -> "done"; else -> "todo" }))
    }

    /** Un toque en una tarjeta: «Mover a…» con las tres columnas. */
    private fun moveTo(i: Item, from: View) {
        val body = kit.column()
        body.addView(page.label("Mover a"))
        body.addView(page.chips(cols.map { (st, name) ->
            name to {
                page.closeSheet()
                statusChange(i, st)?.let { c -> page.change(c, when (st) { Item.Status.DOING -> "En curso: ${i.title}"; Item.Status.DONE -> "Hecho: ${i.title}"; else -> "Por hacer: ${i.title}" }); page.playKey(i.key) }
                Unit
            }
        }, selected = cols.first { it.first == i.status }.second))
        body.addView(page.label("Más"))
        body.addView(page.chips(listOf("Borrar" to { page.closeSheet(); page.remove(i) },
                                       "Historial" to { page.closeSheet(); page.history(Change.TASK, i.id, i.title) })))
        page.sheet(i.title, body, from)
    }

    companion object {
        val R_DONE = View.generateViewId()
        val R_MOVE = View.generateViewId()
    }
}
