package com.aurora

import android.app.Activity
import android.content.Intent
import android.graphics.Paint
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout

/**
 * Compras (0.27): la lista de compras en su propia pestaña de la Agenda, hecha para usarse dentro de la tienda con una mano.
 * Arriba cuánto falta y «Compartir»; luego «Lo de siempre» (solo sugerencias), lo que falta por pasillo en el orden de la
 * tienda, y al final lo que ya está en el carrito con «Limpiar». Mientras está a la vista, la pantalla no se apaga.
 * Es la misma agenda: lo que taches aquí se ve igual en todas partes y sin conexión se guarda en la fila.
 */
class ShoppingTab(page: AgendaPage) : AgendaTab(page) {
    private var store: String? = null
    private var expanded: String? = null
    private var cartOpen = true

    /** La pantalla sigue encendida solo con Compras a la vista (la Agenda en pantalla y esta pestaña elegida). */
    fun awake(on: Boolean) { view.keepScreenOn = on }

    override fun subtitle(): String {
        val v = Shopping.view(AgendaStore.state.items, store)
        return when {
            v.open == 0 && v.inCart == 0 -> "Tu lista está vacía"
            v.open == 0 -> "Todo en el carrito"
            else -> "${v.open} por comprar" + (store?.let { " en $it" } ?: "")
        }
    }

    override fun render(entering: Boolean) {
        staggered.clear()
        column.removeAllViews()
        val all = AgendaStore.state.items
        if (store != null && Shopping.view(all, null).stores.none { Shopping.fold(it) == Shopping.fold(store!!) }) store = null
        val v = Shopping.view(all, store)
        summary(v)
        stores(v)
        usual(all)
        if (v.groups.isEmpty() && v.bought.isEmpty()) {
            column.addView(empty(if (AgendaStore.state.loaded) "Tu lista está vacía. Dime «agrega 2 kg de tortilla a compras» o toca +."
                                 else "Aún no llega tu lista del hub."))
        }
        v.groups.forEach { (aisle, list) ->
            column.addView(kit.groupHead(aisle, list.size).also { staggered.add(it) })
            list.forEach { column.addView(row(it).also { r -> staggered.add(r) }) }
        }
        cart(v)
    }

    // ---------------------------------------------------------------- arriba: cuánto falta y compartir

    private fun summary(v: Shopping.View) {
        val total = v.open + v.inCart
        val box = kit.row().apply {
            background = kit.surface(16, Palette.tint(Palette.mint, 0.20f))
            setPadding(kit.dp(14), kit.dp(10), kit.dp(10), kit.dp(10))
            val ring = RingView(act, kit)
            ring.set(if (total == 0) 0f else v.inCart / total.toFloat(), animate = false)
            addView(ring)
            addView(kit.column().apply {
                setPadding(kit.dp(12), 0, kit.dp(8), 0)
                addView(kit.text(if (total == 0) "Nada por comprar" else "${v.inCart} de $total en el carrito", 16f, Palette.ink, bold = true))
                addView(kit.text(if (v.open == 0) "Toca + para agregar" else "Faltan ${v.open}", 13f, Palette.mist))
            }, kit.lp(0, weight = 1f))
            if (v.open > 0) addView(kit.action("Compartir") { share() })
            contentDescription = if (total == 0) "Nada por comprar" else "${v.inCart} de $total en el carrito. Faltan ${v.open}."
        }
        column.addView(box, kit.lp(top = 8)); staggered.add(box)
    }

    /** El texto de la lista al menú de compartir de Android (WhatsApp, mensajes…): lo mandas tú. */
    private fun share() {
        val text = Shopping.share(AgendaStore.state.items, store)
        if (text.isEmpty()) return
        val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
        runCatching { act.startActivity(Intent.createChooser(send, "Compartir la lista")) }.onFailure { page.say("No hay una app para compartir") }
    }

    private fun stores(v: Shopping.View) {
        if (v.stores.isEmpty()) return
        val row = kit.row()
        val options = listOf<String?>(null) + v.stores
        options.forEach { s ->
            row.addView(kit.chip(s ?: "Todas", s == store) { store = s; expanded = null; render(false); page.refreshTitle() },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = kit.dp(6) })
        }
        column.addView(sideScroller().apply { addView(row) }, kit.lp(top = 10)); staggered.add(row)
    }

    // ---------------------------------------------------------------- lo de siempre (solo sugerencias)

    private fun usual(all: List<Item>) {
        val sug = Shopping.fresh(AgendaStore.suggestions, all).take(8)
        if (sug.isEmpty()) return
        column.addView(kit.groupHead("Lo de siempre").also { staggered.add(it) })
        val row = kit.row()
        sug.forEach { s ->
            row.addView(kit.chip("+ ${s.text}", false) { addNow(s.text, s.qty, s.store, s.aisle) }.apply {
                contentDescription = "Agregar ${s.text}; lo compraste ${s.times} veces"
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = kit.dp(6) })
        }
        column.addView(sideScroller().apply { addView(row) }); staggered.add(row)
    }

    // ---------------------------------------------------------------- filas

    private fun row(i: Item): View {
        val done = i.status == Item.Status.DONE
        val check = CheckView(act, kit).apply {
            set(done, false); tag = "check"
            contentDescription = (if (done) "Sacar del carrito: " else "Ya lo tengo: ") + i.title
            isClickable = true
            setOnClickListener { toggle(i, this) }
        }
        val detail = Shopping.detail(i)
        val text = kit.column().apply {
            addView(kit.text(i.title.replaceFirstChar { it.uppercase() }, 17f, Palette.ink, bold = !done, lines = 2).apply {
                if (done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            })
            if (detail.isNotEmpty()) addView(kit.text(detail, 13f, Palette.mist, lines = 1))
            minimumHeight = kit.dp(56); gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            contentDescription = Shopping.line(i) + (if (i.store.isNotBlank()) ", en ${i.store}" else "") + ". Toca para ver acciones."
            setOnClickListener { open(i.key) }
        }
        val head = kit.row().apply {
            background = kit.surface(14, if (done) Palette.surface else Palette.tint(Palette.mint, 0.10f))
            setPadding(kit.dp(4), kit.dp(2), kit.dp(12), kit.dp(2))
            addView(check)
            addView(text, kit.lp(0, weight = 1f))
            if (done) alpha = 0.7f
        }
        kit.press(text, target = head)
        val acts = kit.row().apply {
            setPadding(kit.dp(4), kit.dp(8), 0, kit.dp(4)); tag = "acts"
            visibility = if (expanded == i.key) View.VISIBLE else View.GONE
        }
        val buttons = listOf(kit.action("Pasillo") { aisle(i) }, kit.action("Tienda") { storeOf(i) },
                             kit.action("Borrar", bad = true) { expanded = null; page.remove(i) })
        buttons.forEach { b -> acts.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = kit.dp(6) }) }
        text.accessAction(TasksTab.R_DONE, if (done) "Sacar del carrito" else "Ya lo tengo") { toggle(i, check) }
        return kit.column().apply { tag = i.key; addView(head); addView(acts); layoutParams = kit.lp(top = 8) }
    }

    private fun open(key: String) {
        val was = expanded
        expanded = if (was == key) null else key
        listOfNotNull(was, expanded).forEach { k -> find(k)?.findViewWithTag<View>("acts")?.let { kit.expand(it, k == expanded) } }
    }

    /** Tachar: la casilla se dibuja y la fila baja al carrito; tocarla otra vez la regresa a la lista. */
    private fun toggle(i: Item, check: CheckView) {
        expanded = null
        if (i.status == Item.Status.DONE) {
            page.change(Change("status", Change.TASK, i.id, mapOf("status" to "todo")), "De vuelta en la lista: ${i.title}")
            page.playKey(i.key)
            return
        }
        if (check.checked) return
        check.set(true, true)
        kit.buzz()
        check.postDelayed({ page.change(Change("status", Change.TASK, i.id, mapOf("status" to "done")), "En el carrito: ${i.title}") },
                          if (kit.still) 0 else 360)
    }

    private fun aisle(i: Item) {
        val body = kit.column()
        body.addView(kit.text("La próxima vez que apuntes «${i.title}» saldrá en el pasillo que elijas.", 13f, Palette.mist).apply { setLineSpacing(0f, 1.15f) })
        body.addView(page.chips(Shopping.AISLES.map { a ->
            a to {
                page.closeSheet(); expanded = null
                if (a != Shopping.aisleOf(i)) page.change(Change("shop", Change.TASK, i.id, mapOf("aisle" to a)), "${i.title}: $a")
                Unit
            }
        }, selected = Shopping.aisleOf(i)), kit.lp(top = 10))
        page.sheet("¿En qué pasillo va?", body)
    }

    private fun storeOf(i: Item) {
        val body = kit.column()
        val known = Shopping.view(AgendaStore.state.items, null).stores
        val input = field("Otra tienda", i.store.takeIf { it.isNotBlank() && known.none { k -> Shopping.fold(k) == Shopping.fold(it) } }.orEmpty())
        fun set(s: String) {
            page.closeSheet(); expanded = null
            if (Shopping.fold(s) != Shopping.fold(i.store))
                page.change(Change("shop", Change.TASK, i.id, mapOf("tienda" to s)), if (s.isEmpty()) "${i.title}: en cualquier tienda" else "${i.title}: en $s")
        }
        if (known.isNotEmpty()) body.addView(page.chips(known.map { s -> s to { set(s) } } + ("Cualquiera" to { set("") }),
                                                        selected = known.firstOrNull { Shopping.fold(it) == Shopping.fold(i.store) } ?: if (i.store.isBlank()) "Cualquiera" else null))
        body.addView(input, kit.lp(top = 12))
        body.addView(kit.action("Guardar", main = true) { set(input.text.toString().trim().take(40)) }, kit.lp(top = 12))
        page.sheet("¿En qué tienda?", body)
    }

    // ---------------------------------------------------------------- el carrito

    private fun cart(v: Shopping.View) {
        if (v.bought.isEmpty()) return
        val chevron = kit.text(if (cartOpen) "⌄" else "›", 18f, Palette.mist).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        val head = kit.row().apply {
            minimumHeight = kit.dp(48)
            addView(kit.text("En el carrito · ${v.bought.size}", 14f, Palette.mist, bold = true), kit.lp(0, weight = 1f))
            addView(chevron)
            isClickable = true
            contentDescription = "En el carrito, ${v.bought.size}. ${if (cartOpen) "Plegar" else "Desplegar"}"
        }
        val box = kit.column().apply { visibility = if (cartOpen) View.VISIBLE else View.GONE }
        v.bought.forEach { box.addView(row(it)) }
        box.addView(kit.action("Limpiar el carrito") { clear() }.apply {
            contentDescription = "Limpiar el carrito: lo comprado sale de la lista y queda en el historial"
        }, kit.lp(top = 12))
        head.setOnClickListener {
            cartOpen = !cartOpen; kit.expand(box, cartOpen)
            chevron.text = if (cartOpen) "⌄" else "›"
            head.contentDescription = "En el carrito, ${v.bought.size}. ${if (cartOpen) "Plegar" else "Desplegar"}"
        }
        column.addView(head, kit.lp(top = 16)); column.addView(box)
    }

    private fun clear() {
        AgendaStore.clearBought { error -> page.say(error ?: "Listo: el carrito quedó vacío. Lo comprado queda en el historial") }
    }

    // ---------------------------------------------------------------- agregar

    /** El + en Compras: qué y, si ya hay tiendas, en cuál. La cantidad va en el texto («2 kg de tortilla»). */
    fun add() {
        page.lastTouch = System.currentTimeMillis()
        val body = kit.column()
        val input = field("Ej.: 2 kg de tortilla", "")
        var chosen = store
        body.addView(input)
        val known = Shopping.view(AgendaStore.state.items, null).stores
        if (known.isNotEmpty()) {
            val holder = android.widget.FrameLayout(act)
            lateinit var paint: () -> Unit
            paint = {
                holder.removeAllViews()
                holder.addView(page.chips((listOf<String?>(null) + known).map { s -> (s ?: "Cualquiera") to { chosen = s; paint() } },
                                          selected = chosen ?: "Cualquiera"))
            }
            paint()
            body.addView(page.label("Tienda")); body.addView(holder)
        }
        body.addView(kit.action("Agregar", main = true) {
            val text = input.text.toString().trim()
            if (text.isEmpty()) { input.error = "Escribe qué comprar"; return@action }
            page.closeSheet()
            addNow(text, null, chosen, null)
        }, kit.lp(top = 18))
        page.sheet("Agregar a compras", body)
        input.requestFocus()
        input.postDelayed({ (act.getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, 0) }, 250)
    }

    /** [qty] y [aisle] null: los saca el hub del texto. Si ya está en la lista, no se repite. */
    private fun addNow(text: String, qty: String?, shop: String?, aisle: String?) {
        Shopping.twin(AgendaStore.state.items, text)?.let { page.say("Ya está en tu lista: ${it.title}"); page.playKey(it.key); return }
        val tmp = AgendaStore.newTmpId()
        val data = mutableMapOf<String, Any?>("text" to text, "list" to "compras")
        qty?.takeIf { it.isNotBlank() }?.let { data["qty"] = it }
        aisle?.takeIf { it in Shopping.AISLES }?.let { data["aisle"] = it }
        shop?.takeIf { it.isNotBlank() }?.let { data["tienda"] = it }
        page.change(Change("add", Change.TASK, tmp, data), "Quedó en tu lista de compras", undoable = false)
        page.playKey("t$tmp")
    }

    private fun field(hint: String, value: String) = EditText(act).apply {
        this.hint = hint; setText(value); setTextColor(Palette.ink); setHintTextColor(Palette.mist); textSize = 16f
        background = kit.surface(12); setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(12))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        minHeight = kit.dp(48)
    }
}
