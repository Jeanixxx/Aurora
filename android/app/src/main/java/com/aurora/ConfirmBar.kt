package com.aurora

import android.app.Activity
import android.view.View
import android.widget.LinearLayout

/** Botones para contestar «¿La envío?» o «¿Anoto…?» sin dictar ni teclear. */
class ConfirmBar(act: Activity, ui: Ui, onYes: () -> Unit, onNo: () -> Unit, onChange: () -> Unit) {
    val view = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        visibility = View.GONE
        val buttons = listOf(
            ui.button("Sí", Palette.mint, primary = true) { hide(); onYes() },
            ui.button("Cambiar", Palette.lilac) { hide(); onChange() },
            ui.button("No", Palette.rose) { hide(); onNo() },
        )
        buttons.forEachIndexed { i, b ->
            addView(b, LinearLayout.LayoutParams(0, ui.dp(48), 1f).apply { if (i > 0) leftMargin = ui.dp(8); bottomMargin = ui.dp(8) })
        }
    }

    /** Aparece en 240 ms con la curva de la app y TalkBack avisa que Aurora espera respuesta. */
    fun show() {
        if (view.visibility == View.VISIBLE) return
        view.visibility = View.VISIBLE
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            view.alpha = 0f; view.translationY = view.resources.displayMetrics.density * 12
            view.animate().alpha(1f).translationY(0f).setDuration(240).setInterpolator(Motion.ease).start()
        }
        view.announceForAccessibility("Aurora espera tu respuesta: Sí, Cambiar o No")
    }

    fun hide() { view.visibility = View.GONE }
}
