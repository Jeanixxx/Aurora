package com.aurora

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar

/** Lo primero que se ve: la aurora grande, un saludo según la hora y tres cosas que puedes pedirle. */
class WelcomeStage(ctx: Context, private val ui: Ui, private val onSuggestion: (text: String, sendNow: Boolean) -> Unit) {
    val orb = AuroraOrb(ctx).apply { layoutParams = LinearLayout.LayoutParams(ui.dp(240), ui.dp(240)) }
    private var shown = true

    private fun chip(ctx: Context, label: String, sendNow: Boolean, text: String) = TextView(ctx).apply {
        this.text = label
        textSize = 14f
        setTextColor(Palette.ink)
        setPadding(ui.dp(18), ui.dp(10), ui.dp(18), ui.dp(10))
        minHeight = ui.dp(48); gravity = Gravity.CENTER_VERTICAL
        background = ui.fill(Palette.surface, 12, Palette.alpha(Palette.ink, 18))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(8) }
        setOnClickListener { onSuggestion(text, sendNow) }
    }

    val view = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, ui.dp(4), 0, ui.dp(8))
        addView(orb)
        addView(TextView(ctx).apply {
            text = Greeting.forHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) + ", señor"
            textSize = 28f
            typeface = ui.serif
            setTextColor(Palette.ink)
        })
        addView(TextView(ctx).apply {
            text = "¿En qué te ayudo?"
            textSize = 17f
            typeface = ui.light
            setTextColor(Palette.mist)
            setPadding(0, ui.dp(2), 0, 0)
        })
        addView(TextView(ctx).apply {
            text = "No envío nada sin que lo confirmes."
            textSize = 12f
            setTextColor(Palette.mist)
            setPadding(0, ui.dp(10), 0, ui.dp(10))
        })
        addView(chip(ctx, "¿Qué me escribieron?", true, "¿Qué me escribieron?"))
        addView(chip(ctx, "Recuérdame algo", false, "Recuérdame "))
        addView(chip(ctx, "Agenda una cita", false, "Agéndame "))
    }

    /** Se retira con suavidad al primer mensaje. Devuelve true solo la primera vez (para mostrar la esfera pequeña). */
    fun hide(): Boolean {
        if (!shown) return false
        shown = false
        view.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).setDuration(240).setInterpolator(Motion.ease).withEndAction { view.visibility = View.GONE }.start()
        return true
    }
}
