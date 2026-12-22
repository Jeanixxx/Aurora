package com.aurora

import android.app.Activity
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

/**
 * «Hoy» (0.27): como el tablero de un coche, de un vistazo. Arriba el saludo con la fecha y un anillo de lo que llevas; luego
 * un carrusel más bajo con una carta por cada cosa de hoy (las de los lados asoman) y puntos que dicen dónde vas; abajo cuatro
 * mosaicos: tu dinero (Ábaco), Compras, tus 3 de hoy y los mensajes sin leer. Todo sale de la misma agenda que el Calendario
 * (AgendaStore y las citas del teléfono): lo que marques aquí se ve igual en las demás ventanas. La esfera no se toca.
 */
class TodayPage(private val act: Activity, private val ui: Ui) {
    private val kit = Kit(act, ui)
    private val column = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(4), 0, ui.dp(24)) }
    private val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(column) }
    val view: View = scroll

    /** Un mosaico pide abrir otra ventana: «compras» o «tasks» (lo conecta MainActivity). */
    var onOpen: ((String) -> Unit)? = null

    /** Al marcar algo hecho aquí, las demás ventanas se ponen al día (también lo hace la agenda compartida). */
    var onChanged: (() -> Unit)? = null

    private var unread: List<String> = emptyList()
    private var unreadCount = 0
    private var unreadOpen = false
    private var money: Pair<String, String>? = null
    private var moneyRead = false
    private var front = 0
    private var ringPlayed = false
    private val onData: () -> Unit = { render() }

    init {
        AgendaStore.listen(onData)
        render()
    }

    /** La pantalla se cierra (o se rehace por el modo oscuro): deja de escuchar la agenda. */
    fun dispose() { AgendaStore.unlisten(onData) }

    fun refresh() {
        CalendarReader.forget()   // pudo haber citas nuevas desde la última vez
        Thread {
            val (ok, snap) = AbacoReader.read(act)
            val m = if (ok) TodayCards.moneyTile(snap) else null
            act.runOnUiThread { money = m; moneyRead = ok; render() }
        }.start()
        if (HubClient.token.isNotEmpty()) HubClient.get("/today") { r ->
            // de /today solo se toman los mensajes sin leer: lo de la agenda sale de la misma copia que el Calendario
            val o = if (r.ok) runCatching { JSONObject(r.body) }.getOrNull() else null
            act.runOnUiThread {
                if (o != null) { unread = strings(o.optJSONArray("unread")); unreadCount = o.optInt("unread_count") }
                render()
            }
        }
        render()
    }

    private fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.optString(it) }

    // ---------------------------------------------------------------- todo

    private fun render() {
        val today = LocalDate.now().toString()
        val nowKey = AgendaStore.nowIso().take(16)
        val events = CalendarReader.between(act, LocalDate.now(), 1).orEmpty()
        val cards = TodayCards.build(AgendaStore.state, events, today, nowKey)
        val (gone, total) = TodayCards.progress(cards, nowKey)
        val y = scroll.scrollY
        column.removeAllViews()
        header(today, gone, total)
        when {
            cards.isNotEmpty() -> carousel(cards)
            AgendaStore.state.loaded -> column.addView(freeDay(), kit.lp(top = 6))
            else -> column.addView(Headline.empty(act, ui, "Aún no llega tu agenda del hub."))
        }
        tiles(today)
        scroll.post { scroll.scrollTo(0, y) }
    }

    // ---------------------------------------------------------------- saludo, fecha y anillo

    private fun header(today: String, gone: Int, total: Int) {
        val (hello, sub) = TodayCards.header(LocalTime.now().hour, today, gone, total, AgendaStore.online)
        val ring = RingView(act, kit)
        val play = !ringPlayed && total > 0
        ring.set(if (total == 0) 0f else gone / total.toFloat(), animate = play)
        if (play) ringPlayed = true
        val count = kit.text(if (total == 0) "—" else "$gone/$total", 13f, Palette.ink, bold = true).apply {
            gravity = Gravity.CENTER; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val row = kit.row().apply {
            setPadding(ui.dp(4), ui.dp(6), ui.dp(2), ui.dp(8))
            addView(kit.column().apply {
                addView(TextView(act).apply { text = hello; textSize = 28f; typeface = ui.serif; setTextColor(Palette.ink) })
                addView(kit.text(sub, 13f, Palette.mist))
            }, kit.lp(0, weight = 1f))
            addView(FrameLayout(act).apply {
                addView(ring)
                addView(count, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            })
            contentDescription = "$hello. $sub" + if (total > 0) ". Llevas $gone de $total." else ""
        }
        column.addView(row)
    }

    // ---------------------------------------------------------------- carrusel (más bajo: las de los lados asoman)

    private fun carousel(cards: List<TodayCard>) {
        val width = (act.resources.displayMetrics.widthPixels * 0.74f).toInt()
        val gap = ui.dp(10)
        val scroller = SideScroller(act).apply { page = width + gap; clipToPadding = false }
        val strip = kit.row().apply { gravity = Gravity.TOP }
        cards.forEachIndexed { n, c -> strip.addView(card(c, n, cards.size), LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = gap }) }
        scroller.addView(strip)
        val dots = Dots(cards.size)
        scroller.onPage = { front = it; dots.paint(it) }
        column.addView(scroller, kit.lp(top = 4))
        column.addView(dots.view, kit.lp(top = 10))
        val start = front.coerceIn(0, cards.size - 1)
        dots.paint(start)
        scroller.post { scroller.goTo(start, animate = false) }
    }

    /** Dónde vas en el carrusel: un punto por carta, el actual alargado (con más de 12, «3 de 20»). */
    private inner class Dots(private val n: Int) {
        val view = kit.row().apply { gravity = Gravity.CENTER; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE; minimumHeight = ui.dp(12) }
        private val many = n > 12
        private val label = kit.text("", 12f, Palette.mist)
        private val dots = if (many) emptyList() else List(n) { View(act) }

        init {
            if (many) view.addView(label)
            else dots.forEach { d -> view.addView(d, LinearLayout.LayoutParams(ui.dp(6), ui.dp(6)).apply { leftMargin = ui.dp(3); rightMargin = ui.dp(3) }) }
        }

        fun paint(i: Int) {
            if (many) label.text = "${i + 1} de $n"
            dots.forEachIndexed { k, d ->
                val on = k == i
                d.background = GradientDrawable().apply { cornerRadius = ui.dp(3).toFloat(); setColor(if (on) Palette.lilac else Palette.alpha(Palette.mist, 90)) }
                d.layoutParams = (d.layoutParams as LinearLayout.LayoutParams).apply { width = ui.dp(if (on) 16 else 6) }
            }
            view.contentDescription = "Carta ${i + 1} de $n" + if (n > 1) ". Desliza para ver más." else ""
        }
    }

    private fun card(c: TodayCard, n: Int, total: Int): View {
        val tone = when { c.late -> Palette.rose; c.kind == TodayCard.Kind.EVENT -> Palette.peach
                          c.kind == TodayCard.Kind.REMINDER -> Palette.lilac; else -> Palette.mint }
        val label = when { c.late -> "Vencido"; c.kind == TodayCard.Kind.EVENT -> "Cita"
                           c.kind == TodayCard.Kind.REMINDER -> "Recordatorio"; else -> "Pendiente" }
        val lateDay = c.item?.day?.takeIf { c.late && it != LocalDate.now().toString() }
        val whenText = when {
            lateDay != null -> Agenda.shortDate(lateDay) + (c.time?.let { " · $it" } ?: "")
            c.time == null -> if (c.kind == TodayCard.Kind.EVENT) "Todo el día" else "Sin hora"
            c.end != null -> "${c.time} – ${c.end}"
            else -> c.time
        }
        return kit.column().apply {
            tag = c.key
            background = kit.surface(20, Palette.tint(tone, if (c.done) 0.12f else 0.26f))
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
            minimumHeight = ui.dp(128)
            addView(kit.row().apply {
                addView(kit.text(label, 12f, Palette.ink, bold = true).apply {
                    background = kit.surface(10, Palette.tint(tone, 0.55f)); setPadding(ui.dp(8), ui.dp(3), ui.dp(8), ui.dp(3))
                })
                addView(View(act), kit.lp(0, h = 1, weight = 1f))
                addView(kit.text(whenText, 18f, Palette.ink, lines = 1).apply { typeface = ui.serif })
            })
            addView(kit.text(c.title, 17f, Palette.ink, bold = true, lines = 2).apply {
                setLineSpacing(0f, 1.08f); setPadding(0, ui.dp(8), 0, 0)
                if (c.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            })
            addView(kit.row().apply {
                setPadding(0, ui.dp(6), 0, 0)
                val where = c.where.ifBlank { if (c.item == null) "Del calendario del teléfono" else "" }
                addView(kit.text(where, 12f, Palette.mist, lines = 1), kit.lp(0, weight = 1f))
                val item = c.item
                if (item != null) addView(if (c.done) kit.action("Reabrir") { reopen(item) } else kit.action("Hecho", main = true) { done(item) })
            })
            if (c.done) alpha = 0.75f
            contentDescription = "$label ${n + 1} de $total: ${c.title}, $whenText" + (if (c.where.isNotBlank()) ", ${c.where}" else "") +
                (if (c.done) ", hecho" else "")
        }
    }

    /** Sin nada hoy: una tarjeta con el degradado de la aurora en lugar del texto gris. */
    private fun freeDay() = kit.column().apply {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Palette.tint(Palette.mint, 0.38f), Palette.tint(Palette.lilac, 0.38f),
                                                                                     Palette.tint(Palette.rose, 0.30f))).apply { cornerRadius = ui.dp(20).toFloat() }
        setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18))
        minimumHeight = ui.dp(128)
        addView(TextView(act).apply { text = "Día libre"; textSize = 26f; typeface = ui.serif; setTextColor(Palette.ink) })
        addView(kit.text("Sin citas, recordatorios ni pendientes para hoy.", 14f, Palette.ink).apply { setPadding(0, ui.dp(4), 0, 0) })
        contentDescription = "Día libre: sin citas, recordatorios ni pendientes para hoy."
    }

    // ---------------------------------------------------------------- mosaicos

    private fun tiles(today: String) {
        val t = TodayCards.tiles(AgendaStore.state, today)
        val m = money
        val moneyDetail = m?.second?.ifBlank { null }
            ?: if (m != null) "Toca para abrir Ábaco" else if (moneyRead) "Ábaco no trae el total" else "Aparece cuando Ábaco comparta su copia"
        val moneyTile = tile("Tu dinero", m?.first ?: "—", moneyDetail, Palette.mint) {
            act.packageManager.getLaunchIntentForPackage("mx.abaco.app")?.let { runCatching { act.startActivity(it) } }
        }
        val shopTile = tile("Compras", if (t.shopping == 0) "Nada" else "${t.shopping}",
                            if (t.shopping == 0) "Tu lista está vacía" else t.shoppingNames.joinToString(", "), Palette.peach) { onOpen?.invoke("compras") }
        val topTile = tile("Mis 3 de hoy", "${t.tops}/${Agenda.TOP}",
                           if (t.tops == 0) "Elige tus prioridades" else t.topNames.joinToString(", "), Palette.lilac) { onOpen?.invoke("tasks") }
        val list = kit.column().apply {
            background = ui.card(16)
            setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(8))
            unread.forEach { addView(kit.text(it, 15f, Palette.ink).apply { setLineSpacing(0f, 1.25f); setPadding(0, ui.dp(3), 0, ui.dp(3)) }) }
            visibility = if (unreadOpen && unread.isNotEmpty()) View.VISIBLE else View.GONE
        }
        val msgTile = tile("Mensajes", if (unreadCount == 0) "Al día" else "$unreadCount", unread.firstOrNull() ?: "Nada sin leer", Palette.rose) {
            if (unread.isNotEmpty()) { unreadOpen = !unreadOpen; kit.expand(list, unreadOpen) }
        }
        column.addView(kit.groupHead("De un vistazo"), kit.lp(top = 6))
        column.addView(pair(moneyTile, shopTile))
        column.addView(pair(topTile, msgTile), kit.lp(top = 10))
        column.addView(list, kit.lp(top = 10))
    }

    private fun pair(a: View, b: View) = kit.row().apply {
        gravity = Gravity.TOP
        addView(a, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { rightMargin = ui.dp(5) })
        addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { leftMargin = ui.dp(5) })
    }

    private fun tile(title: String, value: String, detail: String, tone: Int, onTap: () -> Unit) = kit.column().apply {
        background = kit.surface(18, Palette.tint(tone, 0.22f))
        setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
        minimumHeight = ui.dp(104)
        addView(kit.text(title, 12f, Palette.mist, bold = true, lines = 1))
        addView(TextView(act).apply {
            text = value; textSize = 24f; typeface = ui.serif; setTextColor(Palette.ink); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, ui.dp(2), 0, ui.dp(2))
        })
        addView(kit.text(detail, 12f, Palette.mist, lines = 2))
        isClickable = true
        kit.press(this)
        setOnClickListener { onTap() }
        contentDescription = "$title: $value. $detail"
    }

    // ---------------------------------------------------------------- marcar

    private fun change(i: Item): Change? = when {
        i.isReminder -> Change("complete", Change.REMINDER, i.id)
        i.isTask -> Change("status", Change.TASK, i.id, mapOf("status" to "done"))
        else -> null
    }

    private fun done(i: Item) {
        val c = change(i) ?: return
        Haptics.play(act, Haptics.Kind.TAP)
        val p = AgendaStore.act(c)
        onChanged?.invoke()
        Notice.show(act, "Hecho: ${i.title.take(60)}", "Deshacer") { AgendaStore.undo(p) }
    }

    private fun reopen(i: Item) {
        val c = when { i.isReminder -> Change("reopen", Change.REMINDER, i.id); i.isTask -> Change("status", Change.TASK, i.id, mapOf("status" to "todo")); else -> null } ?: return
        val p = AgendaStore.act(c)
        onChanged?.invoke()
        Notice.show(act, "Reabierto: ${i.title.take(60)}", "Deshacer") { AgendaStore.undo(p) }
    }
}
