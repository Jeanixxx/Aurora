package com.aurora

import android.app.Activity
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * La agenda (0.24): Calendario, Recordatorios, Pendientes, Compras (0.27) y Notas en una sola ventana del deslizador, con
 * barra inferior.
 *
 * Por qué así: el deslizador de ventanas se queda con los gestos de lado, y la agenda los necesita (deslizar una fila,
 * columnas del tablero, arrastrar). Con la barra, las cuatro vistas se eligen con el pulgar, abajo, y los gestos de lado
 * dentro de la agenda no cambian de ventana por accidente. Desde el borde de la pantalla (o la cabecera) se sigue pasando
 * a Hoy o a «Lo que sé de ti». El modo coche (ventana 0) nunca se toca desde aquí.
 */
class AgendaPage(private val act: Activity, private val ui: Ui, private val overlay: FrameLayout) {
    enum class Tab(val label: String, val add: String) {
        CALENDAR("Calendario", "Nuevo pendiente para el día que ves"), REMINDERS("Recordatorios", "Nuevo recordatorio"),
        TASKS("Pendientes", "Nuevo pendiente"), SHOPPING("Compras", "Agregar a compras"), NOTES("Notas", "Nueva nota")
    }

    val kit = Kit(act, ui)
    private val content = FrameLayout(act)
    private val header = kit.title("Calendario")
    private val sub = kit.text("", 13f, Palette.mist)
    private val offline = kit.text("", 12f, Palette.ink, bold = true).apply {
        background = kit.surface(12, Palette.tint(Palette.peach, 0.4f)); setPadding(kit.dp(10), kit.dp(6), kit.dp(10), kit.dp(6))
        visibility = View.GONE; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val toast = LinearLayout(act)
    private val toastText = kit.text("", 14f, Palette.onInk)
    private val toastUndo = kit.text("Deshacer", 14f, Palette.onInk, bold = true)
    private var toastHide: Runnable? = null
    private val icons = mutableListOf<TabIcon>()
    private val labels = mutableListOf<TextView>()
    private val indicator = View(act)
    private val bar = LinearLayout(act)
    private val fab = TextView(act)

    var tab = Tab.CALENDAR
        private set
    private val calendar = CalendarTab(this)
    private val reminders = RemindersTab(this)
    private val tasks = TasksTab(this)
    private val shopping = ShoppingTab(this)
    private val notes = NotesTab(this)
    private fun current(): AgendaTab = when (tab) {
        Tab.CALENDAR -> calendar; Tab.REMINDERS -> reminders; Tab.TASKS -> tasks; Tab.SHOPPING -> shopping; Tab.NOTES -> notes
    }

    /** 0.27: la Agenda está (o deja de estar) a la vista en el deslizador. En Compras la pantalla no se apaga mientras compras. */
    fun visible(on: Boolean) { shopping.awake(on && tab == Tab.SHOPPING) }
    private var onScreen = false

    /** Cuándo la tocó la persona por última vez (para no moverla sola mientras la usa). */
    var lastTouch = 0L

    /** Hay un dedo en la agenda: lo que llegue del hub espera a que lo levante (no se rehace la vista bajo el dedo). */
    private var touching = false
    private var stale = false

    val view: View = object : LinearLayout(act) {
        override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> touching = true
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    touching = false
                    if (stale) post { if (!touching && ghost == null && stale) renderNow() }
                }
            }
            return super.dispatchTouchEvent(e)
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        val top = kit.row().apply {
            setPadding(kit.dp(4), kit.dp(4), 0, kit.dp(2))
            addView(kit.column().apply { addView(header); addView(sub) }, kit.lp(0, weight = 1f))
            addView(offline)
        }
        addView(top)
        val body = FrameLayout(act)
        body.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        buildToast()
        body.addView(toast, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            bottomMargin = kit.dp(78); leftMargin = kit.dp(4); rightMargin = kit.dp(4)
        })
        buildFab()
        body.addView(fab, FrameLayout.LayoutParams(kit.dp(56), kit.dp(56), Gravity.BOTTOM or Gravity.END).apply { bottomMargin = kit.dp(12); rightMargin = kit.dp(4) })
        addView(body, kit.lp(h = 0, weight = 1f))
        buildBar()
        addView(bar)
    }

    private val onData: () -> Unit = { if (touching || ghost != null) stale = true else renderNow() }

    /** Hay un dedo encima o algo se arrastra: no es momento de rehacer la vista. */
    val busy get() = touching || ghost != null

    /** Atrás: cierra lo que esté abierto encima (hoja, tarjeta flotante, arrastre). Devuelve false si no había nada. */
    fun back(): Boolean {
        if (ghost != null) { dragItem?.let { endDrag(it, -1f, -1f, false) }; return true }
        if (floating != null) { unfloat(); return true }
        if (sheetView != null) { closeSheet(); return true }
        return false
    }

    init {
        content.addView(current().view)
        AgendaStore.listen(onData)
        renderNow()
    }

    /** La pantalla se cierra (o se rehace por el modo oscuro): deja de escuchar la agenda. */
    fun dispose() { AgendaStore.unlisten(onData); onLeave() }

    // ---------------------------------------------------------------- barra inferior

    private fun buildBar() {
        bar.orientation = LinearLayout.HORIZONTAL
        bar.background = kit.surface(20)
        bar.elevation = kit.dp(2).toFloat()
        val holder = FrameLayout(act)
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        Tab.values().forEachIndexed { i, t ->
            val icon = TabIcon(act, kit, i).also { icons.add(it) }
            // 0.27: cinco pestañas: letra de 11 para que «Recordatorios» quepa en un quinto del ancho
            val label = kit.text(t.label, 11f, Palette.mist).apply {
                gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            }.also { labels.add(it) }
            row.addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                minimumHeight = kit.dp(60)
                setPadding(0, kit.dp(8), 0, kit.dp(8))
                addView(icon); addView(label)
                contentDescription = t.label
                isClickable = true
                kit.press(this)
                setOnClickListener { select(t, fromUser = true) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        indicator.background = GradientDrawable().apply { setColor(Palette.tint(Palette.lilac, 0.3f)); cornerRadius = kit.dp(14).toFloat() }
        holder.addView(indicator, FrameLayout.LayoutParams(0, kit.dp(48), Gravity.CENTER_VERTICAL).apply { topMargin = 0 })
        holder.addView(row)
        holder.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ -> placeIndicator(r - l, animate = false) }
        bar.addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        paintBar()
    }

    private fun placeIndicator(width: Int, animate: Boolean) {
        if (width <= 0) return
        val slot = width / Tab.values().size
        val lp = indicator.layoutParams as FrameLayout.LayoutParams
        val w = slot - kit.dp(16)
        if (lp.width != w) { lp.width = w; indicator.layoutParams = lp }
        val x = (slot * tab.ordinal + kit.dp(8)).toFloat()
        if (animate && !kit.still) indicator.animate().translationX(x).setDuration(320).setInterpolator(kit.barSpring).start()
        else indicator.translationX = x
    }

    private fun paintBar() {
        icons.forEachIndexed { i, ic -> ic.on = i == tab.ordinal }
        labels.forEachIndexed { i, l -> l.setTextColor(if (i == tab.ordinal) Palette.ink else Palette.mist); l.typeface = if (i == tab.ordinal) ui.medium else null }
        (bar.getChildAt(0) as FrameLayout).getChildAt(1).let { row ->
            (row as LinearLayout).let { r -> for (i in 0 until r.childCount) r.getChildAt(i).isSelected = i == tab.ordinal }
        }
    }

    private fun buildFab() {
        fab.text = "+"; fab.textSize = 28f; fab.gravity = Gravity.CENTER; fab.setTextColor(Palette.onAccent)
        fab.includeFontPadding = false   // sin el relleno de la fuente, el «+» queda al centro de verdad
        fab.background = GradientDrawable().apply { setColor(Palette.lilac); cornerRadius = kit.dp(18).toFloat() }
        fab.elevation = kit.dp(4).toFloat()
        kit.press(fab)
        // desde el calendario, el pendiente nuevo va al día que estás viendo (como el «+» del prototipo)
        fab.setOnClickListener {
            when (tab) {
                Tab.CALENDAR -> create("task", calendar.currentDay(), byHand = false)
                Tab.SHOPPING -> shopping.add()   // 0.27: su propia hoja (cantidad y tienda, sin «para cuándo»)
                else -> create()
            }
        }
        fab.contentDescription = tab.add
    }

    /** Cambia de vista. [fromUser]: la tocaste (con animación de entrada en su dirección). */
    fun select(t: Tab, fromUser: Boolean = false, animate: Boolean = true) {
        if (fromUser) lastTouch = System.currentTimeMillis()
        val dir = t.ordinal.compareTo(tab.ordinal)
        if (t == tab) { current().scrollTop(); return }
        tab = t
        content.removeAllViews()
        content.addView(current().view)
        shopping.awake(onScreen && t == Tab.SHOPPING)
        placeIndicator((bar.getChildAt(0) as FrameLayout).width, animate)
        paintBar()
        fab.contentDescription = t.add
        renderNow(enterDir = if (animate) dir else null)
        if (fromUser) kit.buzz()
        content.announceForAccessibility(t.label)
    }

    fun calendarTab() = calendar
    fun tasksTab() = tasks
    fun shoppingTab() = shopping

    private fun renderNow(enterDir: Int? = null) {
        stale = false
        val c = current()
        c.render(enterDir != null)
        header.text = tab.label
        sub.text = c.subtitle()
        sub.visibility = if (sub.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        val n = AgendaStore.queued
        offline.visibility = if (!AgendaStore.online || n > 0) View.VISIBLE else View.GONE
        offline.text = if (!AgendaStore.online) "Sin conexión" + (if (n > 0) " · $n en fila" else "") else "Enviando $n…"
        offline.contentDescription = if (!AgendaStore.online) "Sin conexión con el hub. Los cambios se guardan aquí y se mandan al volver." else offline.text
        if (enterDir != null) { kit.enter(c.view, enterDir); c.stagger() }
    }

    fun refreshTitle() { sub.text = current().subtitle() }

    // ---------------------------------------------------------------- lo que Aurora hizo (ui)

    /** Abre la vista pedida («la semana del 22», «el tablero», «lo de hoy»). */
    fun apply(v: UiView?, window: String) {
        when (window) {
            "calendar" -> select(Tab.CALENDAR, animate = false)
            "reminders" -> select(Tab.REMINDERS, animate = false)
            "tasks", "board" -> select(if (v?.filter == "compras") Tab.SHOPPING else Tab.TASKS, animate = false)   // hub viejo: filtro «compras»
            "compras" -> select(Tab.SHOPPING, animate = false)
            "notes" -> select(Tab.NOTES, animate = false)
        }
        if (window == "board") tasks.setMode(board = true)
        if (v != null) {
            if (tab == Tab.CALENDAR) calendar.show(v.calendar, v.date)
            if (tab == Tab.TASKS) { v.tasks?.let { tasks.setMode(board = it == "board") }; v.filter?.let { tasks.setFilter(it) } }
        }
        renderNow()
    }

    /** Antes de pedir los datos nuevos: lo borrado se encoge y se va. */
    fun prepare(ops: List<UiOp>) {
        if (kit.still) return
        ops.take(UiCommand.MAX_ANIMATED).filter { it.op == "deleted" }.forEach { op -> current().find(op.key)?.let { kit.vanish(it) } }
    }

    /** Con los datos ya nuevos: lo agregado hace «pop» con halo, lo hecho dibuja la palomita, lo movido vuela. */
    fun play(ops: List<UiOp>) {
        if (kit.still) return
        val shown = ops.take(UiCommand.MAX_ANIMATED)
        // un evento agregado o cambiado de día en el calendario: se abre ese Día
        if (tab == Tab.CALENDAR) shown.firstOrNull { (it.op == "added" || it.op == "changed") && it.kind != "note" }?.let { op ->
            val day = op.day ?: AgendaStore.state.items.firstOrNull { i -> (if (i.isReminder) "r" else "t") + i.id == op.key }?.day
            if (day != null) calendar.show("day", day)
        }
        current().view.post { shown.forEach { op -> current().play(op) } }
    }

    // ---------------------------------------------------------------- aviso con «Deshacer»

    private fun buildToast() {
        toast.orientation = LinearLayout.HORIZONTAL; toast.gravity = Gravity.CENTER_VERTICAL
        toast.background = GradientDrawable().apply { setColor(Palette.ink); cornerRadius = kit.dp(14).toFloat() }
        toast.setPadding(kit.dp(16), kit.dp(6), kit.dp(8), kit.dp(6))
        toast.elevation = kit.dp(6).toFloat()
        toast.visibility = View.GONE
        toast.addView(toastText, kit.lp(0, weight = 1f))
        toastUndo.minHeight = kit.dp(48); toastUndo.gravity = Gravity.CENTER; toastUndo.setPadding(kit.dp(12), 0, kit.dp(12), 0)
        toast.addView(toastUndo)
        // sobre la tinta del aviso: el mismo color de su texto (de noche la tinta es clara y el menta no se leería)
        toastUndo.setTextColor(Palette.onInk)
        toastUndo.paintFlags = toastUndo.paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
    }

    /** El aviso dura 4.5 s; entra en 240 ms y sale en 180. Se anuncia a TalkBack. */
    fun say(message: String, undo: (() -> Unit)? = null) {
        toastHide?.let { toast.removeCallbacks(it) }
        toastText.text = message
        toastUndo.visibility = if (undo != null) View.VISIBLE else View.GONE
        toastUndo.setOnClickListener { undo?.invoke(); say("Listo, lo regresé") }
        if (toast.visibility != View.VISIBLE) {
            toast.visibility = View.VISIBLE
            if (!kit.still) { toast.alpha = 0f; toast.translationY = kit.dp(12).toFloat(); toast.animate().alpha(1f).translationY(0f).setDuration(240).setInterpolator(kit.ease).start() }
        }
        toast.announceForAccessibility(message + if (undo != null) ". Puedes deshacerlo." else "")
        toastHide = Runnable { hideToast() }.also { toast.postDelayed(it, UNDO_MS) }
    }

    private fun hideToast() {
        toastHide?.let { toast.removeCallbacks(it) }
        if (toast.visibility != View.VISIBLE) return
        if (kit.still) { toast.visibility = View.GONE; return }
        toast.animate().alpha(0f).translationY(kit.dp(12).toFloat()).setDuration(180).setInterpolator(kit.ease).withEndAction { toast.visibility = View.GONE }.start()
    }

    // ---------------------------------------------------------------- cambios desde la pantalla

    /**
     * Hace un cambio de la persona: revisa las reglas, pregunta la madrugada, lo aplica y ofrece «Deshacer».
     * [delayed]: borrar (no sale del teléfono hasta que pasa el aviso, así «Deshacer» no tiene que revivirlo).
     */
    fun change(c: Change, message: String, delayed: Boolean = false, undoable: Boolean = true) {
        val s = AgendaStore.state
        AgendaEdit.problem(s, c, AgendaStore.today())?.let { say(it); kit.buzz(); return }
        AgendaEdit.needsEarlyConfirm(s, c)?.let { time ->
            val body = kit.column()
            body.addView(kit.text("Va a sonar a las $time, de madrugada.", 15f, Palette.ink))
            body.addView(kit.row().apply {
                addView(kit.action("Cancelar") { closeSheet() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = kit.dp(8) })
                addView(kit.action("Sí, de madrugada", main = true) { closeSheet(); change(c.with("confirm_early", true), message, delayed, undoable) },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }, kit.lp(top = 16))
            sheet("¿A las $time de la madrugada?", body)
            return
        }
        lastTouch = System.currentTimeMillis()
        val p = AgendaStore.act(c, if (delayed) UNDO_MS + 300 else 0)
        say(message, if (undoable) ({ AgendaStore.undo(p) }) else null)
    }

    // ---------------------------------------------------------------- hojas inferiores

    private var sheetView: View? = null
    private var opener: View? = null

    /** Hoja inferior: entra en 300 ms con el fondo oscuro al 45 %, sale en 200. El foco entra en ella y vuelve al cerrarla. */
    fun sheet(title: String, body: View, from: View? = null): TextView {
        closeSheet(animate = false)
        val heading = kit.text(title, 18f, Palette.ink, bold = true).apply { if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true }
        opener = from
        val scrim = FrameLayout(act).apply {
            setBackgroundColor(Color.argb(115, 0, 0, 0))
            isClickable = true; isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnClickListener { closeSheet() }
        }
        val panel = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = kit.surface(24, Palette.surface, topOnly = true)
            setPadding(kit.dp(20), kit.dp(10), kit.dp(20), kit.dp(24))
            isClickable = true
            addView(View(act).apply { background = GradientDrawable().apply { setColor(Palette.alpha(Palette.mist, 90)); cornerRadius = kit.dp(3).toFloat() } },
                    LinearLayout.LayoutParams(kit.dp(36), kit.dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = kit.dp(10) })
            addView(heading)
            addView(ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(body) }, kit.lp(top = 8))
        }
        scrim.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            topMargin = kit.dp(80)
        })
        scrim.isFocusableInTouchMode = true
        scrim.setOnKeyListener { _, code, e -> if (code == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_UP) { closeSheet(); true } else false }
        overlay.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        sheetView = scrim
        // el fondo no se puede enfocar mientras la hoja está abierta
        for (i in 0 until overlay.childCount) overlay.getChildAt(i).let { if (it !== scrim) it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        scrim.requestFocus()
        if (!kit.still) {
            scrim.alpha = 0f; scrim.animate().alpha(1f).setDuration(200).start()
            panel.translationY = kit.dp(300).toFloat(); panel.animate().translationY(0f).setDuration(300).setInterpolator(kit.ease).start()
        }
        panel.post { panel.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED) }
        return heading
    }

    fun closeSheet(animate: Boolean = true) {
        val s = sheetView ?: return
        sheetView = null
        (act.getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(s.windowToken, 0)
        for (i in 0 until overlay.childCount) overlay.getChildAt(i).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        val done = { overlay.removeView(s); opener?.let { o -> o.requestFocus(); o.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED) }; opener = null }
        if (!animate || kit.still) { done(); return }
        s.animate().alpha(0f).setDuration(200).setInterpolator(kit.ease).withEndAction { done() }.start()
    }

    fun sheetOpen() = sheetView != null

    /** Fila de chips que se acomoda en varias líneas. */
    fun chips(items: List<Pair<String, () -> Unit>>, selected: String? = null, bad: Set<String> = setOf("Borrar")): View {
        val wrap = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        var line: LinearLayout? = null; var used = 0
        val max = act.resources.displayMetrics.widthPixels - kit.dp(56)
        items.forEach { (label, run) ->
            val chip = kit.chip(label, label == selected, bad = label in bad) { run() }
            chip.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val w = chip.measuredWidth + kit.dp(8)
            if (line == null || used + w > max) { line = kit.row().also { wrap.addView(it, kit.lp(top = 8)) }; used = 0 }
            line!!.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = kit.dp(8) })
            used += w
        }
        return wrap
    }

    fun label(t: String) = kit.text(t, 13f, Palette.mist, bold = true).apply { setPadding(0, kit.dp(14), 0, 0) }

    // ---------------------------------------------------------------- crear

    /** El botón +: Recordatorio, Pendiente o Nota. Si escribes una hora en un pendiente, cambia solo a Recordatorio. */
    fun create(kind: String? = null, day: String? = null, byHand: Boolean = kind != null) {
        lastTouch = System.currentTimeMillis()
        var k = kind ?: when (tab) { Tab.CALENDAR, Tab.REMINDERS -> "rem"; Tab.TASKS, Tab.SHOPPING -> "task"; Tab.NOTES -> "note" }
        var chosenByHand = byHand
        var autoRem = false
        var whenRem = "tm9"; var whenTask = if (day != null) "cur" else "today"
        var typed: Pair<String, String>? = null   // la hora que escribiste («a las 5» → hoy 17:00), como opción elegida
        val today = AgendaStore.today()
        val far = day != null && day != today && day != Agenda.add(today, 1)
        val body = kit.column()
        val input = EditText(act).apply {
            hint = "¿Qué hay que hacer?"; setTextColor(Palette.ink); setHintTextColor(Palette.mist); textSize = 16f
            background = kit.surface(12); setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(12))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minHeight = kit.dp(48)
        }
        val kinds = FrameLayout(act); val options = FrameLayout(act)
        lateinit var redraw: () -> Unit
        redraw = {
            kinds.removeAllViews(); options.removeAllViews()
            kinds.addView(chips(listOf("Recordatorio" to { k = "rem"; chosenByHand = true; redraw() }, "Pendiente" to { k = "task"; chosenByHand = true; redraw() },
                                       "Nota" to { k = "note"; chosenByHand = true; redraw() }),
                                selected = when (k) { "rem" -> "Recordatorio"; "task" -> "Pendiente"; else -> "Nota" }))
            val o = kit.column()
            when (k) {
                "rem" -> {
                    o.addView(label("Cuándo"))
                    val opts = mutableListOf("m10" to "En 10 min", "h1" to "En 1 hora", "t18" to "Hoy 18:00", "tm9" to "Mañana 09:00")
                    if (far) opts.add("cur9" to "${Agenda.shortDate(day!!)} 09:00")
                    typed?.let { (d, t) ->
                        val l = "${Agenda.dayLabel(d, today)} $t"
                        val same = opts.firstOrNull { it.second == l }   // «mañana a las 9» ya es «Mañana 09:00»: no se repite
                        if (same == null) opts.add(0, "typed" to l) else if (whenRem == "typed") whenRem = same.first
                    }
                    o.addView(chips(opts.map { (id, l) -> l to { whenRem = id; redraw() } }, selected = opts.firstOrNull { it.first == whenRem }?.second))
                }
                "task" -> {
                    o.addView(label("Para cuándo"))
                    val opts = mutableListOf("today" to "Hoy", "tom" to "Mañana", "none" to "Sin fecha")
                    if (far) opts.add(2, "cur" to Agenda.shortDate(day!!))
                    if (day != null && !far) whenTask = if (whenTask == "cur") (if (day == today) "today" else "tom") else whenTask
                    o.addView(chips(opts.map { (id, l) -> l to { whenTask = id; redraw() } }, selected = opts.firstOrNull { it.first == whenTask }?.second))
                }
            }
            options.addView(o)
            sheetTitle?.text = when (k) { "rem" -> "Nuevo recordatorio"; "task" -> "Nuevo pendiente"; else -> "Nueva nota" }
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                // detección automática: una hora en el texto de un pendiente lo vuelve recordatorio (si no elegiste tú el tipo),
                // y esa hora se ofrece ya elegida; si la borras, vuelve a pendiente (como el prototipo)
                val text = s?.toString().orEmpty()
                val now = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
                val found = Agenda.timeIn(text, today, now)
                val before = typed
                typed = found
                if (found != null && whenRem == "tm9") whenRem = "typed"
                if (found == null && whenRem == "typed") whenRem = "tm9"
                when {
                    !chosenByHand && k == "task" && Agenda.looksTimed(text) -> { k = "rem"; autoRem = true; redraw() }
                    !chosenByHand && autoRem && k == "rem" && !Agenda.looksTimed(text) -> { k = "task"; autoRem = false; redraw() }
                    k == "rem" && found != before -> redraw()
                }
            }
        })
        redraw()
        body.addView(kinds)
        body.addView(input, kit.lp(top = 12))
        body.addView(options)
        body.addView(kit.action("Guardar", main = true) {
            val text = input.text.toString().trim()
            if (text.isEmpty()) { input.error = "Escribe qué es"; return@action }
            save(k, text, whenRem, whenTask, day, typed)
            closeSheet()
        }, kit.lp(top = 18))
        sheetTitle = sheet(when (k) { "rem" -> "Nuevo recordatorio"; "task" -> "Nuevo pendiente"; else -> "Nueva nota" }, body, fab)
        input.requestFocus()
        input.postDelayed({ (act.getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, 0) }, 250)
    }

    private var sheetTitle: TextView? = null

    /**
     * 0.26: antes de guardar un pendiente o recordatorio, si ya hay algo abierto que parece lo mismo, se pregunta (la misma regla
     * que usa Aurora por voz). Así no queda una copia viva cuando tachas la otra.
     */
    private fun save(k: String, text: String, whenRem: String, whenTask: String, day: String?, typed: Pair<String, String>?) {
        val twin = if (k == "note") null else AgendaStore.state.items.firstOrNull {
            (it.isReminder || it.isTask) && !it.isDone && it.occurrence == 0 && Similar.same(it.title, text)
        }
        if (twin == null) { saveNow(k, text, whenRem, whenTask, day, typed); return }
        val body = kit.column()
        body.addView(kit.text("Ya tienes el ${if (twin.isReminder) "recordatorio" else "pendiente"} «${twin.title}»" +
                              (twin.day?.let { " para ${Agenda.dayLabel(it, AgendaStore.today()).lowercase()}" + (twin.time?.let { t -> " a las $t" } ?: "") } ?: "") +
                              ". Si es lo mismo, cámbialo en vez de crear otro.", 15f, Palette.ink).apply { setLineSpacing(0f, 1.2f) })
        body.addView(kit.row().apply {
            addView(kit.action("Es lo mismo") { closeSheet(); say("No creé otro: «${twin.title.take(40)}» ya existe") },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = kit.dp(8) })
            addView(kit.action("Crear otro", main = true) { closeSheet(); saveNow(k, text, whenRem, whenTask, day, typed) },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }, kit.lp(top = 16))
        sheet("¿Ya lo tenías?", body)
    }

    private fun saveNow(k: String, text: String, whenRem: String, whenTask: String, day: String?, typed: Pair<String, String>?) {
        val today = AgendaStore.today()
        val nowMin = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        val tmp = AgendaStore.newTmpId()
        when (k) {
            "rem" -> {
                val (d, t) = when (whenRem) {
                    "m10" -> (if (nowMin + 10 >= 1440) Agenda.add(today, 1) else today) to Agenda.hm((nowMin + 10) % 1440)
                    "h1" -> (if (nowMin + 60 >= 1440) Agenda.add(today, 1) else today) to Agenda.hm((nowMin + 60) % 1440)
                    "t18" -> today to "18:00"
                    "cur9" -> (day ?: today) to "09:00"
                    "typed" -> typed ?: (Agenda.add(today, 1) to "09:00")
                    else -> Agenda.add(today, 1) to "09:00"
                }
                // «en 10 min» a las 2 de la mañana lo pidió la persona explícitamente
                change(Change("add", Change.REMINDER, tmp, mapOf("text" to text, "day" to d, "time" to t, "confirm_early" to (whenRem == "m10" || whenRem == "h1"))),
                       "Te lo recuerdo ${Agenda.dayLabel(d, today).lowercase()} a las $t", undoable = false)
            }
            "task" -> {
                val d = when (whenTask) { "today" -> today; "tom" -> Agenda.add(today, 1); "cur" -> day; else -> null }
                change(Change("add", Change.TASK, tmp, mapOf("text" to text, "day" to d)),
                       if (d == null) "Quedó en tus pendientes" else "Pendiente para ${Agenda.dayLabel(d, today).lowercase()}",
                       undoable = false)
            }
            else -> change(Change("add", Change.NOTE, tmp, mapOf("text" to text)), "Nota guardada", undoable = false)
        }
        playKey(when (k) { "rem" -> "r$tmp"; "task" -> "t$tmp"; else -> "n$tmp" })
    }

    /** Hace «pop» en lo recién creado o soltado, cuando ya está en pantalla. */
    fun playKey(key: String) { current().view.post { current().find(key)?.let { kit.pop(it); kit.halo(it) } } }

    // ---------------------------------------------------------------- mover (la alternativa a arrastrar)

    /** «Mover a…» de una cosa del calendario: detalle y a dónde llevarla, sin arrastrar. También para TalkBack. */
    fun moveSheet(i: Item, from: View?) {
        val today = AgendaStore.today()
        val body = kit.column()
        body.addView(kit.text((if (i.day != null) Agenda.longDate(i.day) + " · " else "") + Agenda.range(i) +
                              (Agenda.repeatLabel(i.repeat)?.let { " · ↻ $it" } ?: "") + if (i.note.isNotEmpty()) ". ${i.note}" else "", 14f, Palette.mist))
        val k = Change.kindOf(i)
        val op = if (i.isReminder) "reschedule" else "schedule"
        val opts = mutableListOf<Pair<String, () -> Unit>>()
        fun go(day: String?, time: String?, msg: String) {
            closeSheet()
            change(Change(op, k, i.id, mapOf("day" to day, "time" to time)), msg)
        }
        opts.add("Hoy" to { go(today, i.time, "Pasó a hoy") })
        opts.add("Mañana" to { go(Agenda.add(today, 1), i.time, "Pasó a mañana") })
        if (i.day != null) {
            opts.add("Un día antes" to { go(Agenda.add(i.day, -1), i.time, "Pasó al ${Agenda.shortDate(Agenda.add(i.day, -1))}") })
            opts.add("Un día después" to { go(Agenda.add(i.day, 1), i.time, "Pasó al ${Agenda.shortDate(Agenda.add(i.day, 1))}") })
        }
        if (i.time != null && i.day != null) {
            val m = Agenda.mins(i.time)
            if (m >= 60) opts.add("Una hora antes" to { go(i.day, Agenda.hm(m - 60), "Programado a las ${Agenda.hm(m - 60)}") })
            if (m < 23 * 60) opts.add("Una hora después" to { go(i.day, Agenda.hm(m + 60), "Programado a las ${Agenda.hm(m + 60)}") })
        }
        if (i.isTask) opts.add("Sin fecha" to { go(null, null, "Quedó sin fecha") })
        // cualquier día y cualquier hora sin arrastrar (la alternativa completa al arrastre)
        opts.add("Elegir día…" to {
            val d = Agenda.date(i.day ?: today)
            android.app.DatePickerDialog(act, { _, y, m, dd ->
                val picked = java.time.LocalDate.of(y, m + 1, dd).toString()
                go(picked, i.time ?: if (i.isReminder) "09:00" else null, "Pasó al ${Agenda.shortDate(picked)}")
            }, d.year, d.monthValue - 1, d.dayOfMonth).show()
        })
        opts.add("Elegir hora…" to {
            val m = i.time?.let { Agenda.mins(it) } ?: (9 * 60)
            android.app.TimePickerDialog(act, { _, h, mm ->
                val t = Agenda.hm(h * 60 + mm)
                go(i.day ?: today, t, "Programado a las $t")
            }, m / 60, m % 60, true).show()
        })
        body.addView(label("Mover a"))
        body.addView(chips(opts))
        body.addView(label("Más"))
        val more = mutableListOf<Pair<String, () -> Unit>>()
        if (i.isReminder) more.add((if (i.done) "Reabrir" else "Hecho") to { closeSheet(); change(Change(if (i.done) "reopen" else "complete", k, i.id), if (i.done) "Reabierto" else "Hecho: ${i.title}") })
        else more.add((if (i.isDone) "Reabrir" else "Hecho") to { closeSheet(); change(Change("status", k, i.id, mapOf("status" to if (i.isDone) "todo" else "done")), if (i.isDone) "Reabierto" else "Hecho: ${i.title}") })
        more.add("Borrar" to { closeSheet(); remove(i) })
        more.add("Historial" to { closeSheet(); history(Change.kindOf(i), i.id, i.title) })
        body.addView(chips(more))
        sheet(i.title, body, from)
    }

    /** 0.26: lo que le pasó a una cosa (creada, movida, hecha, desde dónde), leído del hub. */
    fun history(kind: String, id: Int, title: String) {
        val body = kit.column()
        val wait = kit.text("Pidiendo el historial al hub…", 14f, Palette.mist)
        body.addView(wait)
        sheet("Historial: ${title.take(40)}", body)
        AgendaStore.history(kind, id) { lines, error ->
            if (!sheetOpen()) return@history
            body.removeAllViews()
            when {
                error != null -> body.addView(kit.text(error, 14f, Palette.mist))
                lines.isNullOrEmpty() -> body.addView(kit.text("Aún no hay cambios anotados (el historial empezó con esta versión).", 14f, Palette.mist))
                else -> lines.forEach { body.addView(kit.text(it, 14f, Palette.ink).apply { setLineSpacing(0f, 1.2f); setPadding(0, kit.dp(6), 0, kit.dp(6)) }) }
            }
        }
    }

    /** Borrar por gesto o por toque: al instante, con «Deshacer» por 4.5 s. */
    fun remove(i: Item) = change(Change("delete", Change.kindOf(i), i.id), "Se borró: ${i.title}", delayed = true)

    // ---------------------------------------------------------------- arrastrar

    private var ghost: TextView? = null
    private var trash: TextView? = null
    private var dragItem: Item? = null
    private var dragX = 0f; private var dragY = 0f
    private var overTrash = false
    private val edgeScroll = object : Runnable {
        override fun run() {
            if (ghost == null) return
            if (current().autoScroll(dragX, dragY)) moveDrag(dragX, dragY)
            view.postOnAnimation(this)
        }
    }
    private var dropTargets: List<Pair<View, (Float, Float) -> Change?>> = emptyList()
    private var hovered: View? = null

    /** Empieza un arrastre: un «fantasma» sigue al dedo y aparece la papelera abajo. */
    fun startDrag(i: Item, targets: List<Pair<View, (Float, Float) -> Change?>>, x: Float, y: Float) {
        dropTargets = targets
        dragItem = i; overTrash = false
        val g = kit.text(i.title, 14f, Palette.ink, bold = true, lines = 1).apply {
            background = kit.tinted(Agenda.lookOf(i, "${AgendaStore.nowIso().take(16)}"), 12, strong = true)
            setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10)); elevation = kit.dp(8).toFloat()
        }
        overlay.addView(g, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ghost = g
        val t = kit.text("Soltar aquí para borrar", 14f, Palette.onAccent, bold = true).apply {
            gravity = Gravity.CENTER; background = kit.surface(16, Palette.rose); elevation = kit.dp(6).toFloat()
        }
        overlay.addView(t, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(64), Gravity.BOTTOM).apply {
            leftMargin = kit.dp(24); rightMargin = kit.dp(24); bottomMargin = kit.dp(24)
        })
        trash = t
        if (!kit.still) { t.alpha = 0f; t.animate().alpha(1f).setDuration(160).start(); g.scaleX = .9f; g.scaleY = .9f; g.animate().scaleX(1.05f).scaleY(1.05f).setDuration(140).start() }
        moveDrag(x, y)
        view.postOnAnimation(edgeScroll)
    }

    private fun inside(v: View, x: Float, y: Float): Boolean { val r = Rect(); return v.getGlobalVisibleRect(r) && r.contains(x.toInt(), y.toInt()) }

    fun moveDrag(x: Float, y: Float) {
        dragX = x; dragY = y
        val loc = IntArray(2); overlay.getLocationOnScreen(loc)
        ghost?.let { it.translationX = x - loc[0] - kit.dp(30); it.translationY = y - loc[1] - kit.dp(52) }
        val over = dropTargets.firstOrNull { inside(it.first, x, y) }?.first
        (hovered as? Timeline)?.let { if (it !== over) it.guideAt(null) }
        (over as? Timeline)?.guideAt(y)
        if (over !== hovered && over is Timeline) { hovered?.foreground = null; hovered = over; return }
        if (over !== hovered) {
            hovered?.foreground = null
            over?.foreground = GradientDrawable().apply { cornerRadius = kit.dp(12).toFloat(); setStroke(kit.dp(2), Palette.lilac); setColor(Palette.alpha(Palette.lilac, 30)) }
            hovered = over
        }
        val onTrash = trash?.let { inside(it, x, y) } == true
        if (onTrash != overTrash) {
            overTrash = onTrash
            trash?.let { t ->
                t.background = kit.surface(16, if (onTrash) Palette.blend(Palette.rose, Palette.bad, 0.55f) else Palette.rose)
                t.text = if (onTrash) "Suelta para borrar" else "Soltar aquí para borrar"
                if (!kit.still) t.animate().scaleX(if (onTrash) 1.04f else 1f).scaleY(if (onTrash) 1.04f else 1f).setStartDelay(0).setDuration(140).setInterpolator(kit.ease).start()
            }
            if (onTrash) kit.buzz()
        }
    }

    /** Suelta: papelera (borrar con «Deshacer»), un día, una hora o una columna. Fuera de todo, no pasa nada. */
    fun endDrag(i: Item, x: Float, y: Float, dropped: Boolean): Boolean {
        val onTrash = trash?.let { inside(it, x, y) } == true
        val target = dropTargets.firstOrNull { inside(it.first, x, y) }
        hovered?.foreground = null; (hovered as? Timeline)?.guideAt(null); hovered = null
        ghost?.let { overlay.removeView(it) }; ghost = null
        trash?.let { overlay.removeView(it) }; trash = null
        dropTargets = emptyList()
        dragItem = null; overTrash = false
        view.removeCallbacks(edgeScroll)
        if (stale) view.post { if (!touching) renderNow() }
        if (!dropped) return false
        if (onTrash) { remove(i); return true }
        val c = target?.second?.invoke(x, y) ?: return false
        val msg = when (c.op) {
            "status" -> when (c.str("status")) { "doing" -> "En curso: ${i.title}"; "done" -> "Hecho: ${i.title}"; else -> "Por hacer: ${i.title}" }
            else -> when {
                c.str("day") == null -> "Quedó sin fecha"
                c.str("time") != null && c.str("time") != i.time -> "Programado a las ${c.str("time")}"
                c.data.containsKey("time") && c.str("time") == null -> "Quedó sin hora el ${Agenda.shortDate(c.str("day")!!)}"
                else -> "Pasó al ${Agenda.shortDate(c.str("day")!!)}"
            }
        }
        change(c, msg)
        playKey(i.key)
        return true
    }

    // ---------------------------------------------------------------- tarjeta flotante (mantener pulsado)

    private var floating: View? = null

    /** Tarjeta de detalle encima de lo que mantienes pulsado (o debajo si no cabe). Se va al soltar. */
    fun float(card: View, anchor: View) {
        unfloat()
        card.visibility = View.INVISIBLE
        overlay.addView(card, FrameLayout.LayoutParams(minOf(kit.dp(300), overlay.width - kit.dp(24)), ViewGroup.LayoutParams.WRAP_CONTENT))
        floating = card
        card.post {
            val a = Rect(); anchor.getGlobalVisibleRect(a)
            val o = IntArray(2); overlay.getLocationOnScreen(o)
            val w = card.width; val h = card.height
            val left = (a.centerX() - w / 2 - o[0]).coerceIn(kit.dp(12), maxOf(kit.dp(12), overlay.width - w - kit.dp(12)))
            var top = a.top - h - kit.dp(10) - o[1]
            if (top < kit.dp(8)) top = minOf(a.bottom + kit.dp(10) - o[1], overlay.height - h - kit.dp(8))
            card.translationX = left.toFloat(); card.translationY = top.toFloat()
            card.visibility = View.VISIBLE
            if (!kit.still) { card.alpha = 0f; card.scaleX = .94f; card.scaleY = .94f; card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(kit.ease).start() }
            card.announceForAccessibility(card.contentDescription ?: "")
        }
    }

    fun unfloat() { floating?.let { overlay.removeView(it) }; floating = null }

    fun onLeave() { AgendaStore.sendDelayed(); closeSheet(animate = false); unfloat(); shopping.awake(false) }

    /** 0.27: el deslizador dice si la Agenda quedó a la vista (para la pantalla encendida de Compras). */
    fun onShown(on: Boolean) { onScreen = on; visible(on) }

    companion object { const val UNDO_MS = 4500L }
}

/** Lo que tiene cada vista de la agenda. */
abstract class AgendaTab(protected val page: AgendaPage) {
    protected val kit get() = page.kit
    protected val act get() = kit.act
    protected val column: LinearLayout = LinearLayout(page.kit.act).apply { orientation = LinearLayout.VERTICAL; setPadding(0, page.kit.dp(4), 0, page.kit.dp(140)) }
    open val view: View by lazy { ScrollView(act).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; addView(column) } }
    protected val staggered = mutableListOf<View>()

    abstract fun render(entering: Boolean)
    open fun subtitle(): String = ""
    open fun scrollTop() { (view as? ScrollView)?.let { if (kit.still) it.scrollTo(0, 0) else it.smoothScrollTo(0, 0) } }

    /** Arrastrando cerca del borde de arriba o de abajo: la lista se desplaza sola. true si se movió. */
    open fun autoScroll(x: Float, y: Float): Boolean {
        val sv = view as? ScrollView ?: return false
        val r = Rect(); if (!sv.getGlobalVisibleRect(r)) return false
        val zone = kit.dp(56)
        val dy = when { y < r.top + zone -> -kit.dp(10); y > r.bottom - zone -> kit.dp(10); else -> 0 }
        if (dy == 0 || !sv.canScrollVertically(dy)) return false
        sv.scrollBy(0, dy); return true
    }
    fun stagger() { kit.stagger(staggered.toList()) }

    /** La vista con esa llave (r12, t4, n3) en pantalla, si está. */
    open fun find(key: String): View? = column.findViewWithTag(key)

    /** Lo que Aurora cambió: se anima en su lugar y la lista se desplaza hasta dejarlo a la vista. */
    open fun play(op: UiOp) {
        val v = find(op.key) ?: return
        (view as? ScrollView)?.let { sv -> val r = Rect(); v.getDrawingRect(r); sv.offsetDescendantRectToMyCoords(v, r); sv.requestChildRectangleOnScreen(v, r, false) }
        when (op.op) {
            "added", "reopened", "topped", "moved" -> { kit.pop(v); kit.halo(v) }
            "changed" -> kit.halo(v)
            "done" -> { (v.findViewWithTag<View>("check") as? CheckView)?.set(true, true); v.alpha = .45f; v.translationX = kit.dp(8).toFloat()
                        v.animate().alpha(1f).translationX(0f).setStartDelay(260).setDuration(160).setInterpolator(kit.ease)
                            .withEndAction { v.animate().setStartDelay(0) }.start() }
        }
    }

    protected fun nowKey() = AgendaStore.nowIso().take(16)

    protected fun empty(t: String) = kit.text(t, 15f, Palette.mist).apply { setPadding(kit.dp(4), kit.dp(20), kit.dp(4), kit.dp(8)); setLineSpacing(0f, 1.25f) }

    /** Contenedor horizontal que suelta el gesto en su orilla (ver SideScroller). */
    protected fun sideScroller() = SideScroller(act)
}
