package com.aurora

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** Puntos de las ventanas y el nombre de la que estás viendo. Tocar un punto te lleva a esa ventana. */
class PageIndicator(ctx: Context, private val ui: Ui, private val titles: List<String>, private val quiet: Set<Int> = emptySet(),
                    private val onPick: (Int) -> Unit) : LinearLayout(ctx) {
    private val label = TextView(ctx).apply { textSize = 12f; setTextColor(Palette.mist); gravity = Gravity.CENTER; text = titles.firstOrNull().orEmpty() }
    private var current = 0

    private val dots = object : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val gap = ui.dp(32).toFloat()   // 0.24.1: cada punto con 32 dp de ancho y 48 de alto para tocarlo (antes 16)

        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((gap * titles.size).toInt() + ui.dp(12), ui.dp(48))

        override fun onDraw(c: Canvas) {
            val cy = height / 2f
            titles.indices.forEach { i ->
                val cx = ui.dp(6) + gap * i + gap / 2
                paint.color = if (i == current) Palette.lilac else Palette.alpha(Palette.mist, 190)
                val half = if (i == current) ui.dp(5).toFloat() else ui.dp(3).toFloat()
                c.drawRoundRect(RectF(cx - half, cy - ui.dp(3), cx + half, cy + ui.dp(3)), ui.dp(3).toFloat(), ui.dp(3).toFloat(), paint)
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP) onPick(((e.x - ui.dp(6)) / gap).toInt().coerceIn(0, titles.size - 1))
            return true
        }
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(dots, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(label, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        label.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE   // TalkBack dice a qué ventana llegaste
        dots.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = true
        describe()
        // con TalkBack: deslizar arriba/abajo sobre los puntos cambia de ventana
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.isScrollable = true
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean = when (action) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { onPick((current + 1).coerceAtMost(titles.size - 1)); true }
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { onPick((current - 1).coerceAtLeast(0)); true }
                else -> super.performAccessibilityAction(host, action, args)
            }
        }
    }

    private fun describe() { contentDescription = "Ventana ${titles[current]}, ${current + 1} de ${titles.size}" }

    fun select(i: Int) {
        current = i
        label.text = titles[i]
        label.visibility = if (i in quiet) View.GONE else View.VISIBLE
        describe()
        dots.invalidate()
    }
}
