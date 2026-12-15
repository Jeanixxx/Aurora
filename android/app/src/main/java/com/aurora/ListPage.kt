package com.aurora

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Una ventana con una lista del hub (recordatorios, pendientes, notas, lo que sé de ti). Cuando Aurora agrega algo,
 * la fila nueva aparece con un destello; cuando quita algo, se tacha y se va. [onClearAll]: botón «Olvidar todo».
 */
class ListPage(
    private val act: Activity, private val ui: Ui, private val title: String, private val subtitle: String,
    private val path: String, private val empty: String, private val parse: (String) -> List<PageItem>,
    private val onClearAll: ((Int) -> Unit)? = null,
) {
    private val column = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(0, ui.dp(8), 0, ui.dp(24)) }
    val view = ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(column) }
    private var current: List<PageItem>? = null
    private var asked = 0   // cada consulta lleva número: una respuesta vieja que llega tarde no pisa a la nueva

    init { render(emptyList(), null, ListDiff.Change(emptySet(), emptyList()), play = false) }

    /** [play]: Aurora cambió algo (o habló de esto): se anima lo agregado y lo quitado. Sin [play] solo se actualiza. */
    fun refresh(play: Boolean = false) {
        if (HubClient.token.isEmpty()) return
        val ticket = ++asked
        HubClient.get(path) { r ->
            if (!r.ok) return@get
            val items = parse(r.body)
            act.runOnUiThread {
                if (ticket != asked || act.isDestroyed) return@runOnUiThread
                val before = current
                current = items
                val change = if (before == null || !play) ListDiff.Change(emptySet(), emptyList()) else ListDiff.compare(before.map { it.key }, items.map { it.key })
                render(items, before, change, play)
            }
        }
    }

    private fun render(items: List<PageItem>, old: List<PageItem>?, change: ListDiff.Change, play: Boolean) {
        val animate = play && ValueAnimator.areAnimatorsEnabled()
        column.removeAllViews()
        column.addView(Headline.make(act, ui, title, if (items.isEmpty()) subtitle else "$subtitle · ${items.size}"))
        if (items.isEmpty() && change.removed.isEmpty()) column.addView(Headline.empty(act, ui, empty))
        items.forEachIndexed { i, item ->
            val row = row(item.text, item.note, item.forget)
            column.addView(row)
            if (animate) if (item.key in change.added) celebrate(row) else reveal(row, i)
        }
        if (animate) change.removed.forEach { (at, key) ->
            val text = old?.firstOrNull { it.key == key }?.text ?: return@forEach   // ya no está en la lista nueva: solo se recuerda el lugar
            val ghost = row(text, "", null).also { column.addView(it, (at + 1).coerceAtMost(column.childCount)) }
            vanish(ghost)
        }
        if (onClearAll != null && items.isNotEmpty()) column.addView(ui.button("Olvidar todo", Palette.rose) { onClearAll.invoke(items.size) })
    }

    private fun row(text: String, note: String, forget: String?) = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ui.dp(16), ui.dp(12), ui.dp(12), ui.dp(12))
        background = ui.card(18)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(8) }
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (note.isNotEmpty()) addView(TextView(act).apply { this.text = note; textSize = 12f; setTextColor(Palette.mist) })
            addView(TextView(act).apply { this.text = text; textSize = 16f; setTextColor(Palette.ink); setLineSpacing(0f, 1.2f); setTextIsSelectable(true) })
        })
        if (forget != null) addView(TextView(act).apply {
            this.text = "Olvidar"; textSize = 13f; setTextColor(Palette.badText); setPadding(ui.dp(12), ui.dp(8), ui.dp(8), ui.dp(8))
            contentDescription = "Olvidar: $text"
            minimumHeight = ui.dp(48)
            setOnClickListener {
                android.app.AlertDialog.Builder(act).setMessage("¿Olvido «${text.take(80)}»?")
                    .setPositiveButton("Olvidar") { _, _ ->
                        HubClient.request("DELETE", forget) { r ->
                            act.runOnUiThread {
                                if (r.ok) refresh(play = true)
                                else android.widget.Toast.makeText(act, "No pude olvidarlo: ${HubClient.explain(r)}", android.widget.Toast.LENGTH_LONG).show()
                            }
                        }
                    }.setNegativeButton("Cancelar", null).show()
            }
        })
    }

    /** Las filas entran una tras otra. */
    private fun reveal(row: View, i: Int) {
        row.alpha = 0f
        row.translationX = ui.dp(28).toFloat()
        row.animate().alpha(1f).translationX(0f).setStartDelay((i * 60L).coerceAtMost(540L)).setDuration(320).start()
    }

    /** Lo nuevo entra con un destello menta que se apaga solo. */
    private fun celebrate(row: View) {
        row.background = ui.fill(Palette.alpha(Palette.mint, 110), 18, Palette.mint)
        row.alpha = 0f
        row.scaleX = 0.9f; row.scaleY = 0.9f
        row.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(260).setDuration(420).setInterpolator(OvershootInterpolator(1.6f)).start()
        row.postDelayed({ row.background = ui.card(18) }, 2200)
    }

    /** Lo quitado se tacha, se desliza y la lista se cierra donde estaba. */
    private fun vanish(row: LinearLayout) {
        (row.getChildAt(0) as LinearLayout).let { box -> (box.getChildAt(box.childCount - 1) as TextView).paintFlags = Paint.STRIKE_THRU_TEXT_FLAG }
        row.animate().alpha(0f).translationX(ui.dp(60).toFloat()).setStartDelay(700).setDuration(450).withEndAction {
            val h = row.height
            ValueAnimator.ofInt(h, 0).apply {
                duration = 220
                addUpdateListener {
                    row.layoutParams = row.layoutParams.apply { height = it.animatedValue as Int }
                    row.requestLayout()
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) {
                        column.removeView(row)
                        // se fue lo último: la ventana explica qué hacer en vez de quedar en blanco
                        if (current.isNullOrEmpty() && column.childCount == 1) column.addView(Headline.empty(act, ui, empty))
                    }
                })
                start()
            }
        }.start()
    }
}
