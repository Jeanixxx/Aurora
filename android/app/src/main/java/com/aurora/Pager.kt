package com.aurora

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import kotlin.math.abs

/** Ventanas que se deslizan de lado, una por pantalla, y se detienen siempre en una. */
class Pager(ctx: Context, private val pages: List<View>, private val onPage: (Int) -> Unit) : HorizontalScrollView(ctx) {
    private val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
    var index = 0
        private set
    /** Cuándo tocó la persona esta pantalla por última vez: si ya lo hizo, Aurora no la regresa sola al chat. */
    @Volatile var lastTouch = 0L
        private set
    private var gestureStart = 0
    private var downX = 0f
    private var downY = 0f

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isFillViewport = true
        pages.forEach { row.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT)) }
        addView(row, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        for (i in 0 until row.childCount) row.getChildAt(i).layoutParams.width = w
        row.requestLayout()
        post { scrollTo(index * width, 0) }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastTouch = System.currentTimeMillis()
        return super.dispatchTouchEvent(ev)
    }

    // un gesto más vertical que horizontal es de la lista de adentro, no de este deslizador
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; gestureStart = index }
            MotionEvent.ACTION_MOVE -> if (abs(ev.y - downY) > abs(ev.x - downX)) return false
        }
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val handled = super.onTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) post { settle() }
        return handled
    }

    private fun settle() {
        val w = width.takeIf { it > 0 } ?: return
        val moved = scrollX - gestureStart * w
        goTo(when {
            moved > w * 0.15f -> gestureStart + 1
            moved < -w * 0.15f -> gestureStart - 1
            else -> gestureStart
        })
    }

    fun goTo(i: Int, smooth: Boolean = true) {
        val target = i.coerceIn(0, pages.size - 1)
        val changed = target != index
        index = target
        if (smooth) smoothScrollTo(target * width, 0) else scrollTo(target * width, 0)
        if (changed) onPage(target)
    }
}
