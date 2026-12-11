package com.aurora

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.LinearGradient
import android.graphics.Shader
import android.text.Spannable
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * La conversación. Tus mensajes van en una burbuja lila muy suave; las respuestas de Aurora no llevan burbuja:
 * se escriben sobre la pantalla como cuando alguien te habla.
 */
class ChatLog(private val ctx: Context, private val ui: Ui) {
    class UserMsg(val mark: SendMark, val label: TextView)
    class Thinking(val view: View, val anim: ValueAnimator, val text: TextView)

    val column = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, ui.dp(8), 0, ui.dp(8))
    }
    val scroll = ScrollView(ctx).apply {
        isVerticalScrollBarEnabled = false
        addView(column)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
    }

    fun scrollToEnd() { scroll.scrollTo(0, column.bottom) }
    private fun follow() { scroll.post { scroll.smoothScrollTo(0, column.bottom) } }

    /** Tu mensaje sube desde la barra de entrada; debajo, una marca indica si llegó. */
    fun addUser(text: String): UserMsg {
        val bubble = TextView(ctx).apply {
            this.text = text
            textSize = 16f
            setTextColor(Palette.ink)
            setTextIsSelectable(true)
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
            maxWidth = ui.dp(300)
            background = ui.fill(Palette.bubble, 22)
        }
        val mark = SendMark(ctx).apply { layoutParams = LinearLayout.LayoutParams(ui.dp(14), ui.dp(14)) }
        val label = TextView(ctx).apply {
            this.text = "Enviando"
            textSize = 11f
            setTextColor(Palette.mist)
            setPadding(ui.dp(5), 0, 0, 0)
        }
        val status = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ui.dp(4), ui.dp(4), 0)
            addView(mark)
            addView(label)
        }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            addView(bubble)
            addView(status)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.END
                topMargin = ui.dp(10)
                bottomMargin = ui.dp(6)
            }
            alpha = 0f
            translationY = ui.dp(36).toFloat()
        }
        column.addView(box)
        box.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(DecelerateInterpolator(1.8f)).start()
        follow()
        return UserMsg(mark, label)
    }

    /** «Pensando» con un brillo que recorre las letras. */
    fun addThinking(): Thinking {
        val tv = TextView(ctx).apply {
            text = "Pensando"
            textSize = 16f
            setTextColor(Palette.mist)
            setPadding(ui.dp(2), ui.dp(8), ui.dp(2), ui.dp(8))
            typeface = ui.light
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val width = tv.paint.measureText("Pensando")
        val anim = ValueAnimator.ofFloat(-width, width * 2f).apply {
            duration = 1500
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val x = it.animatedValue as Float
                tv.paint.shader = LinearGradient(
                    x, 0f, x + width, 0f,
                    intArrayOf(Palette.alpha(Palette.mist, 0x90), Palette.lilac, Palette.alpha(Palette.mist, 0x90)),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP,
                )
                tv.invalidate()
            }
        }
        tv.alpha = 0f
        column.addView(tv)
        tv.animate().alpha(1f).setDuration(240).start()
        anim.start()
        follow()
        return Thinking(tv, anim, tv)
    }

    fun removeThinking(t: Thinking) {
        t.anim.cancel()
        t.text.paint.shader = null
        column.removeView(t.view)
    }

    fun addAurora(text: String, ok: Boolean, animate: Boolean = true, announce: Boolean = false) {
        val tv = TextView(ctx).apply {
            if (announce) accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            textSize = 18f
            setTextColor(if (ok) Palette.ink else Palette.warnText)
            setLineSpacing(0f, 1.25f)
            typeface = ui.light
            setTextIsSelectable(true)
            setPadding(ui.dp(2), ui.dp(8), ui.dp(28), ui.dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            translationY = ui.dp(8).toFloat()
        }
        column.addView(tv)
        tv.animate().translationY(0f).setDuration(280).setInterpolator(DecelerateInterpolator()).start()
        if (animate) typewrite(tv, text) else tv.text = text
    }

    /** Escribe el texto de a poco. El texto completo ya está puesto (solo se oculta el final), así no se reacomoda. */
    private fun typewrite(tv: TextView, full: String) {
        tv.text = full
        val sp = tv.text as? Spannable
        if (!ValueAnimator.areAnimatorsEnabled() || full.length < 4 || sp == null) {
            scrollToEnd()
            return
        }
        val hide = ForegroundColorSpan(android.graphics.Color.TRANSPARENT)
        sp.setSpan(hide, 0, full.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        ValueAnimator.ofInt(0, full.length).apply {
            duration = (full.length * 14L).coerceIn(350L, 1600L)
            interpolator = LinearInterpolator()
            addUpdateListener {
                val n = it.animatedValue as Int
                if (n >= full.length) sp.removeSpan(hide) else sp.setSpan(hide, n, full.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                scrollToEnd()
            }
            start()
        }
    }
}
