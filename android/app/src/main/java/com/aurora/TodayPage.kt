package com.aurora

import android.app.Activity
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * «Hoy» (0.26): arriba una tarjeta delgada y fija con tu dinero (de Ábaco, leído aquí en el teléfono), y debajo un carrusel
 * con una carta por cada cosa de hoy, en el orden en que pasa. Las cartas salen de la misma agenda que el Calendario
 * (AgendaStore y las citas del teléfono): lo que marques aquí se ve igual en el Calendario, Recordatorios y Pendientes.
 */
class TodayPage(private val act: Activity, private val ui: Ui) {
    private val kit = Kit(act, ui)
    private val column = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(24)) }
    private val moneyMain = kit.text("", 16f, Palette.ink, bold = true, lines = 1)
    private val moneyDetail = kit.text("", 12f, Palette.mist, lines = 1)
    private val moneyCard = kit.row().apply {
        background = kit.surface(14, Palette.tint(Palette.mint, 0.24f))
        setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8))
        minimumHeight = ui.dp(48)
        addView(kit.column().apply { addView(moneyMain); addView(moneyDetail) }, kit.lp(0, weight = 1f))
        addView(kit.text("Ábaco ›", 12f, Palette.ink, bold = true))
        isClickable = true
        kit.press(this)
        setOnClickListener { act.packageManager.getLaunchIntentForPackage("mx.abaco.app")?.let { runCatching { act.startActivity(it) } } }
    }
    private val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(column) }
    val view: View = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        // la tarjeta del dinero no se mueve: está fuera de lo que se desplaza
        addView(moneyCard, kit.lp(top = 4))
        addView(scroll, kit.lp(h = 0, weight = 1f))
    }

    /** Al marcar algo hecho aquí, las demás ventanas se ponen al día (también lo hace la agenda compartida). */
    var onChanged: (() -> Unit)? = null

    private var unread: List<String> = emptyList()
    private var unreadCount = 0
    private var front = 0
    private val onData: () -> Unit = { render() }

    init {
        paintMoney(null, "Tu dinero aparece aquí cuando Ábaco comparte su copia con Aurora.")
        AgendaStore.listen(onData)
        render()
    }

    /** La pantalla se cierra (o se rehace por el modo oscuro): deja de escuchar la agenda. */
    fun dispose() { AgendaStore.unlisten(onData) }

    fun refresh() {
        CalendarReader.forget()   // pudo haber citas nuevas desde la última vez
        Thread {
            val (ok, snap) = AbacoReader.read(act)
            val m = if (ok) TodayCards.money(snap) else null
            act.runOnUiThread { paintMoney(m, if (ok) "Ábaco no trae el total disponible." else "Tu dinero aparece aquí cuando Ábaco comparte su copia con Aurora.") }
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

    private fun paintMoney(m: Pair<String, String>?, missing: String) {
        moneyMain.text = m?.first ?: "Tu dinero"
        moneyDetail.text = m?.second?.ifBlank { null } ?: if (m == null) missing else "Toca para abrir Ábaco"
        moneyCard.contentDescription = (m?.let { "${it.first}. ${it.second}" } ?: missing) + ". Toca para abrir Ábaco."
    }

    // ---------------------------------------------------------------- tarjetas

    private fun render() {
        val today = LocalDate.now().toString()
        val nowKey = AgendaStore.nowIso().take(16)
        val events = CalendarReader.between(act, LocalDate.now(), 1).orEmpty()
        val cards = TodayCards.build(AgendaStore.state, events, today, nowKey)
        val (gone, total) = TodayCards.progress(cards, nowKey)
        column.removeAllViews()
        val sub = when {
            !AgendaStore.online -> "Sin conexión: lo último que guardé"
            total == 0 -> Agenda.longDate(today)
            else -> "${Agenda.longDate(today)} · $gone de $total"
        }
        column.addView(Headline.make(act, ui, "Hoy", sub))
        if (cards.isEmpty()) {
            column.addView(Headline.empty(act, ui, if (AgendaStore.state.loaded) "Nada para hoy: sin citas, recordatorios ni pendientes con fecha de hoy."
                                                   else "Aún no llega tu agenda del hub."))
        } else carousel(cards)
        if (unread.isNotEmpty()) {
            column.addView(kit.groupHead("Mensajes sin leer", unreadCount))
            column.addView(kit.column().apply {
                background = ui.card(16)
                setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10))
                unread.forEach { addView(kit.text(it, 15f, Palette.ink).apply { setLineSpacing(0f, 1.25f); setPadding(0, ui.dp(3), 0, ui.dp(3)) }) }
            }, kit.lp(top = 6))
        }
    }

    private fun carousel(cards: List<TodayCard>) {
        val width = (act.resources.displayMetrics.widthPixels * 0.78f).toInt()
        val gap = ui.dp(12)
        val scroller = SideScroller(act).apply { page = width + gap; clipToPadding = false }
        val strip = kit.row().apply { gravity = Gravity.TOP }
        cards.forEachIndexed { n, c -> strip.addView(card(c, n, cards.size), LinearLayout.LayoutParams(width, ui.dp(230)).apply { rightMargin = gap }) }
        scroller.addView(strip)
        val count = kit.text("", 12f, Palette.mist).apply { gravity = Gravity.CENTER; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        fun paint(i: Int) { front = i; count.text = "${i + 1} de ${cards.size}" + if (cards.size > 1) " · desliza para ver más" else "" }
        scroller.onPage = { paint(it) }
        column.addView(scroller, kit.lp(top = 6))
        column.addView(count, kit.lp(top = 8))
        val start = front.coerceIn(0, cards.size - 1)
        paint(start)
        scroller.post { scroller.goTo(start, animate = false) }
    }

    private fun card(c: TodayCard, n: Int, total: Int): View {
        val tone = when { c.late -> Palette.rose; c.kind == TodayCard.Kind.EVENT -> Palette.peach
                          c.kind == TodayCard.Kind.REMINDER -> Palette.lilac; else -> Palette.mint }
        val label = when { c.late -> "Vencido sin hacer"; c.kind == TodayCard.Kind.EVENT -> "Cita"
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
            background = kit.surface(20, Palette.tint(tone, if (c.done) 0.12f else 0.24f))
            setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(14))
            addView(kit.text(label, 12f, Palette.ink, bold = true))
            addView(kit.text(whenText, 26f, Palette.ink).apply { typeface = ui.serif; setPadding(0, ui.dp(4), 0, ui.dp(4)) })
            addView(kit.text(c.title, 18f, Palette.ink, bold = true, lines = 3).apply {
                setLineSpacing(0f, 1.1f)
                if (c.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            })
            if (c.where.isNotBlank()) addView(kit.text(c.where, 13f, Palette.mist, lines = 2).apply { setPadding(0, ui.dp(4), 0, 0) })
            addView(View(act), LinearLayout.LayoutParams(0, 0, 1f))   // empuja el botón abajo
            val item = c.item
            if (item == null) addView(kit.text("Del calendario del teléfono", 12f, Palette.mist))
            else if (c.done) addView(kit.action("Reabrir") { reopen(item) })
            else addView(kit.action("Hecho", main = true) { done(item) })
            if (c.done) alpha = 0.75f
            contentDescription = "$label ${n + 1} de $total: ${c.title}, $whenText" + (if (c.where.isNotBlank()) ", ${c.where}" else "") +
                (if (c.done) ", hecho" else "")
        }
    }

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
