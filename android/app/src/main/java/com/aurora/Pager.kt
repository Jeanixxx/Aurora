package com.aurora

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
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
    /** Cada vez que se desplaza (para despertar lo que estaba en pausa fuera de pantalla). */
    var onScroll: (() -> Unit)? = null
    private var gestureStart = 0
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var heading = -1   // a qué ventana va un desplazamiento hecho por código (mientras tanto no se cuenta como cambio)
    private var velocity: VelocityTracker? = null
    private val flingSpeed = 400 * ctx.resources.displayMetrics.density   // px/s: un golpe rápido corto también cambia de ventana
    // solo en el APK de prueba: deja en logcat dónde quedó cada deslizamiento (lo lee android/capturas/navegacion.sh)
    private val trace = ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
    private val idle = Runnable {
        val w = width.takeIf { it > 0 } ?: return@Runnable
        android.util.Log.i("AuroraPager", "reposo index=$index scrollX=$scrollX w=$w pagina=${(scrollX + w / 2) / w} mitad=${scrollX % w != 0}")
    }
    private fun log(msg: String) { if (trace) android.util.Log.i("AuroraPager", msg) }

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isFillViewport = true
        pages.forEach { row.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT)) }
        addView(row, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    override fun computeScrollDeltaToGetChildRectOnScreen(rect: android.graphics.Rect): Int {
        val delta = super.computeScrollDeltaToGetChildRectOnScreen(rect)
        if (delta != 0) log("foco mueve delta=$delta scrollX=$scrollX foco=${findFocus()?.javaClass?.simpleName}")
        return delta
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        log("tamaño ${oldw}x$oldh -> ${w}x$h scrollX=$scrollX")
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == oldw) return   // solo cambió la altura (teclado, subtítulo): no interrumpir un deslizamiento
        for (i in 0 until row.childCount) row.getChildAt(i).layoutParams.width = w
        row.requestLayout()
        post { scrollTo(index * width, 0) }
    }

    private var traceMoves = 0
    private var traceX = 0f

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastTouch = System.currentTimeMillis()
        if (trace) when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { traceMoves = 0; traceX = ev.x }
            MotionEvent.ACTION_MOVE -> traceMoves++
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                log("gesto ${if (ev.actionMasked == MotionEvent.ACTION_UP) "soltó" else "cancelado"} movimientos=$traceMoves dedo=${(traceX - ev.x).toInt()} scrollX=$scrollX")
        }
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
        val tracker = velocity ?: VelocityTracker.obtain().also { velocity = it }
        tracker.addMovement(ev)
        if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_MOVE) dragging = true
        val handled = super.onTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            tracker.computeCurrentVelocity(1000)
            val vx = tracker.xVelocity
            tracker.recycle()
            velocity = null
            dragging = false
            post { settle(vx) }
        }
        return handled
    }

    private fun settle(vx: Float) {
        val w = width.takeIf { it > 0 } ?: return
        val moved = scrollX - gestureStart * w
        log("soltar desde=$gestureStart scrollX=$scrollX vx=${vx.toInt()} movido=$moved")
        goTo(when {
            vx < -flingSpeed -> gestureStart + 1   // el dedo fue rápido a la izquierda: la siguiente
            vx > flingSpeed -> gestureStart - 1
            moved > w * 0.15f -> gestureStart + 1
            moved < -w * 0.15f -> gestureStart - 1
            else -> gestureStart
        })
    }

    // TalkBack (y otros servicios) desplazan sin tocar la pantalla: la ventana actual se toma de donde quedó
    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        onScroll?.invoke()
        if (trace) { removeCallbacks(idle); postDelayed(idle, 600) }
        val w = width.takeIf { it > 0 } ?: return
        if (heading >= 0) { if (l == heading * w) heading = -1; return }
        if (dragging || l % w != 0) return
        val page = (l / w).coerceIn(0, pages.size - 1)
        if (page != index) { index = page; onPage(page) }
    }

    fun goTo(i: Int, smooth: Boolean = true) {
        val target = i.coerceIn(0, pages.size - 1)
        val changed = target != index
        log("ir a=$target desde=$index scrollX=$scrollX")
        index = target
        heading = if (width > 0 && scrollX != target * width) target else -1
        // con «Quitar animaciones» se salta directo
        if (smooth && android.animation.ValueAnimator.areAnimatorsEnabled()) smoothScrollTo(target * width, 0) else scrollTo(target * width, 0)
        if (changed) onPage(target)
    }
}
