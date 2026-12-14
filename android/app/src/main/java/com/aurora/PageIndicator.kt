package com.aurora

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** Puntos de las ventanas y el nombre de la que estás viendo. Tocar un punto te lleva a esa ventana. */
class PageIndicator(ctx: Context, private val ui: Ui, private val titles: List<String>, private val onPick: (Int) -> Unit) : LinearLayout(ctx) {
    private val label = TextView(ctx).apply { textSize = 12f; setTextColor(Palette.mist); gravity = Gravity.CENTER; text = titles.firstOrNull().orEmpty() }
    private var current = 0

    private val dots = object : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val gap = ui.dp(16).toFloat()

        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((gap * titles.size).toInt() + ui.dp(12), ui.dp(24))

        override fun onDraw(c: Canvas) {
            val cy = height / 2f
            titles.indices.forEach { i ->
                val cx = ui.dp(6) + gap * i + gap / 2
                paint.color = if (i == current) Palette.lilac else Palette.alpha(Palette.mist, 120)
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
        contentDescription = "Ventanas de Aurora"
    }

    fun select(i: Int) {
        current = i
        label.text = titles[i]
        dots.invalidate()
    }
}
