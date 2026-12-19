package com.aurora

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Preguntas con el estilo de Aurora (0.24.1): una hoja inferior con dos botones, en vez del cuadro del sistema (que salía
 * con el tema de Android y oscuro aunque la app fuera clara). Entra en 300 ms, sale en 200, el foco entra en ella, el fondo
 * no se puede enfocar y Atrás la cierra (MainActivity llama a [close]).
 */
object Ask {
    private var open: View? = null
    private var host: ViewGroup? = null

    /** [danger]: la acción borra u olvida (botón en rojo). Tocar fuera o «Cancelar» no hace nada. */
    fun show(act: Activity, message: String, yes: String, danger: Boolean = true, no: String = "Cancelar", onYes: () -> Unit) {
        close(animate = false)
        val root = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        val kit = Kit(act, Ui(act))
        val scrim = FrameLayout(act).apply {
            setBackgroundColor(Color.argb(115, 0, 0, 0))
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnClickListener { close() }
        }
        val panel = kit.column().apply {
            background = kit.surface(24, topOnly = true)
            setPadding(kit.dp(20), kit.dp(20), kit.dp(20), kit.dp(24))
            isClickable = true
            addView(kit.text(message, 16f, Palette.ink).apply { setLineSpacing(0f, 1.2f) })
            addView(kit.row().apply {
                addView(kit.action(no) { close() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = kit.dp(8) })
                addView(kit.action(yes, main = !danger, bad = danger) { close(); onYes() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }, kit.lp(top = 18))
        }
        scrim.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        for (i in 0 until root.childCount) root.getChildAt(i).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        root.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        open = scrim; host = root
        if (!kit.still) {
            scrim.alpha = 0f; scrim.animate().alpha(1f).setDuration(200).start()
            panel.translationY = kit.dp(240).toFloat(); panel.animate().translationY(0f).setDuration(300).setInterpolator(Motion.ease).start()
        }
        panel.post { panel.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED) }
    }

    /** Cierra la pregunta abierta. Devuelve false si no había ninguna. */
    fun close(animate: Boolean = true): Boolean {
        val s = open ?: return false
        val root = host
        open = null; host = null
        root?.let { r -> for (i in 0 until r.childCount) r.getChildAt(i).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO }
        if (!animate || !android.animation.ValueAnimator.areAnimatorsEnabled()) { root?.removeView(s); return true }
        s.animate().alpha(0f).setDuration(200).setInterpolator(Motion.ease).withEndAction { root?.removeView(s) }.start()
        return true
    }
}

/**
 * Avisos cortos con el estilo de Aurora (0.24.1), el mismo de la Agenda, en vez del aviso del sistema: tinta, 4.5 s, entra
 * en 240 ms y sale en 180, se anuncia a TalkBack y puede llevar una acción («Deshacer», «Reintentar»).
 */
object Notice {
    private var view: View? = null

    fun show(act: Activity, message: String, action: String? = null, run: (() -> Unit)? = null) {
        val root = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        view?.let { (it.parent as? ViewGroup)?.removeView(it) }
        val kit = Kit(act, Ui(act))
        val pill = kit.row().apply {
            background = Ui(act).fill(Palette.ink, 14)
            setPadding(kit.dp(16), kit.dp(6), kit.dp(8), kit.dp(6))
            minimumHeight = kit.dp(48)
            elevation = kit.dp(6).toFloat()
            addView(kit.text(message, 14f, Palette.onInk), kit.lp(0, weight = 1f))
            if (action != null && run != null) addView(kit.text(action, 14f, Palette.onInk, bold = true).apply {
                minHeight = kit.dp(48); gravity = Gravity.CENTER; setPadding(kit.dp(12), 0, kit.dp(12), 0)
                paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                setOnClickListener { hide(); run() }
            })
        }
        root.addView(pill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            leftMargin = kit.dp(24); rightMargin = kit.dp(24); bottomMargin = kit.dp(96)
        })
        view = pill
        if (!kit.still) { pill.alpha = 0f; pill.translationY = kit.dp(12).toFloat(); pill.animate().alpha(1f).translationY(0f).setDuration(240).setInterpolator(Motion.ease).start() }
        pill.announceForAccessibility(message)
        pill.postDelayed({ if (view === pill) hide() }, 4500)
    }

    private fun hide() {
        val v = view ?: return
        view = null
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) { (v.parent as? ViewGroup)?.removeView(v); return }
        v.animate().alpha(0f).translationY(v.resources.displayMetrics.density * 12).setDuration(180).setInterpolator(Motion.ease)
            .withEndAction { (v.parent as? ViewGroup)?.removeView(v) }.start()
    }
}
