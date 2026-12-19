package com.aurora

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout

/**
 * Notas (0.24): buscador, «Fijadas» arriba, «Recientes», en un muro de dos columnas con un color suave por nota (sale del
 * id). Tocar una nota abre Borrar, Fijar o Desfijar, Hacer pendiente y Listo.
 */
class NotesTab(page: AgendaPage) : AgendaTab(page) {
    private var query = ""
    private val search = EditText(page.kit.act).apply {
        hint = "Buscar en tus notas"; textSize = 15f; setTextColor(Palette.ink); setHintTextColor(Palette.mist)
        background = page.kit.surface(12); setPadding(page.kit.dp(14), page.kit.dp(10), page.kit.dp(14), page.kit.dp(10))
        inputType = InputType.TYPE_CLASS_TEXT; setSingleLine(true); minHeight = page.kit.dp(48)
        contentDescription = "Buscar en tus notas"
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty(); fill(false) }
        })
    }
    private val wall = LinearLayout(page.kit.act).apply { orientation = LinearLayout.VERTICAL }

    override fun subtitle(): String { val n = AgendaStore.state.notes.size; return "$n ${if (n == 1) "nota" else "notas"}" }

    override fun render(entering: Boolean) {
        staggered.clear()
        if (search.parent == null) { column.addView(search, kit.lp(top = 4)); column.addView(wall) }
        staggered.add(search)
        fill(entering)
    }

    private fun fill(entering: Boolean) {
        wall.removeAllViews()
        val s = AgendaStore.state
        val (pinned, rest) = Agenda.notesView(s.notes, query)
        if (pinned.isEmpty() && rest.isEmpty()) {
            wall.addView(empty(when {
                query.isNotBlank() -> "Ninguna nota coincide con la búsqueda."
                !s.loaded -> "Aún no llegan tus notas del hub."
                else -> "Aún no hay notas. Dime «anótame que…» y aparecerá aquí."
            }))
            return
        }
        if (pinned.isNotEmpty()) { wall.addView(kit.groupHead("Fijadas", pinned.size).also { staggered.add(it) }); wall.addView(grid(pinned)) }
        if (rest.isNotEmpty()) { wall.addView(kit.groupHead(if (pinned.isEmpty()) "Notas" else "Recientes", rest.size).also { staggered.add(it) }); wall.addView(grid(rest)) }
    }

    /** Dos columnas: cada nota va a la más corta (por largo del texto), como un muro. */
    private fun grid(notes: List<Note>): View {
        val left = kit.column(); val right = kit.column()
        var hl = 0; var hr = 0
        notes.forEach { n ->
            val card = note(n)
            val h = 3 + n.text.length / 28
            if (hl <= hr) { left.addView(card); hl += h } else { right.addView(card); hr += h }
            staggered.add(card)
        }
        return kit.row().apply {
            gravity = android.view.Gravity.TOP
            addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = kit.dp(5) })
            addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = kit.dp(5) })
        }
    }

    private fun tone(n: Note) = when (Agenda.noteColor(n.id)) { 0 -> Palette.lilac; 1 -> Palette.mint; 2 -> Palette.peach; else -> Palette.rose }

    private fun note(n: Note) = kit.column().apply {
        tag = n.key
        background = kit.surface(16, Palette.tint(tone(n), 0.24f))
        setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(10))
        addView(kit.text(n.text, 15f, Palette.ink, lines = 9).apply { setLineSpacing(0f, 1.15f) })
        addView(kit.row().apply {
            setPadding(0, kit.dp(8), 0, 0)
            addView(kit.text(Agenda.noteDate(n.createdAt, AgendaStore.today()), 12f, Palette.mist), kit.lp(0, weight = 1f))
            if (n.pin) addView(kit.text("Fijada", 12f, Palette.lilacInk, bold = true))
        })
        layoutParams = kit.lp(top = 10)
        isClickable = true
        contentDescription = n.text.take(140) + (if (n.pin) ". Fijada" else "") + ". Toca para ver acciones."
        kit.press(this)
        setOnClickListener { open(n, this) }
    }

    private fun open(n: Note, from: View) {
        val body = kit.column()
        body.addView(kit.text(n.text, 15f, Palette.ink).apply { setTextIsSelectable(true); setLineSpacing(0f, 1.2f) })
        if (n.id < 0) {   // hub anterior: la nota no trae número, así que no se puede cambiar desde aquí
            body.addView(kit.text("Actualiza el hub para fijar, borrar o convertir esta nota.", 13f, Palette.mist).apply { setPadding(0, kit.dp(12), 0, 0) })
            body.addView(kit.action("Listo", main = true) { page.closeSheet() }, kit.lp(top = 14))
            page.sheet("Nota", body, from); return
        }
        val row1 = kit.row(); val row2 = kit.row()
        fun add(r: LinearLayout, v: View) = r.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = kit.dp(8) })
        add(row1, kit.action(if (n.pin) "Desfijar" else "Fijar") {
            page.closeSheet(); page.change(Change("pin", Change.NOTE, n.id, mapOf("on" to !n.pin)), if (n.pin) "Nota desfijada" else "Nota fijada"); page.playKey(n.key)
        })
        add(row1, kit.action("Hacer pendiente") {
            page.closeSheet()
            // atómico en el hub; «Deshacer» la regresa a nota (borra el pendiente y la vuelve a crear) solo si no ha salido
            page.change(Change("to_task", Change.NOTE, n.id, mapOf("tmp" to AgendaStore.newTmpId())), "Ahora es un pendiente sin fecha", delayed = true)
        })
        add(row2, kit.action("Borrar", bad = true) {
            page.closeSheet(); page.change(Change("delete", Change.NOTE, n.id), "Se borró la nota", delayed = true)
        })
        add(row2, kit.action("Listo", main = true) { page.closeSheet() })
        body.addView(row1, kit.lp(top = 16)); body.addView(row2, kit.lp(top = 8))
        page.sheet(Agenda.noteDate(n.createdAt, AgendaStore.today()).ifEmpty { "Nota" }, body, from)
    }
}
