package com.aurora

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import kotlin.math.abs

/**
 * Ventanas que se deslizan de lado, una por pantalla, y se detienen siempre en una.
 *
 * 0.24.2: el deslizador decide solo a qué ventana va. Antes, HorizontalScrollView movía la vista por su cuenta hacia el
 * campo con foco (el de escribir en el chat) cada vez que cambiaba la altura (se escondía el teclado, se ocultaba el nombre
 * de la ventana en la Agenda, salía el subtítulo) y la dejaba a la mitad o en otra ventana; y un toque durante la animación
 * medía el deslizamiento contra la ventana de destino y te regresaba. Ahora: sin desplazamientos por foco ni inercia propia
 * del HorizontalScrollView, la animación es nuestra, el gesto se mide por lo que recorrió el dedo y, al soltar, si algo la
 * dejó entre dos ventanas, vuelve a la que toca.
 */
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
    private var settling = false   // soltó el dedo y settle() todavía no decide
    private var slide: ValueAnimator? = null   // la animación hacia una ventana (mientras corre no se cuenta como cambio)
    private val ease = DecelerateInterpolator(1.6f)
    private var velocity: VelocityTracker? = null
    private val flingSpeed = 400 * ctx.resources.displayMetrics.density   // px/s: un golpe rápido corto también cambia de ventana
    // solo en el APK de prueba: deja en logcat dónde quedó cada deslizamiento (lo lee android/capturas/navegacion.sh)
    private val trace = ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
    private val idle = Runnable {
        val w = width.takeIf { it > 0 } ?: return@Runnable
        Log.i("AuroraPager", "reposo index=$index scrollX=$scrollX w=$w pagina=${(scrollX + w / 2) / w} mitad=${scrollX % w != 0}")
    }
    private fun log(msg: String) { if (trace) Log.i("AuroraPager", msg) }

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isFillViewport = true
        pages.forEach { row.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT)) }
        addView(row, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // nunca moverse para mostrar la vista con foco (eso lo hacía HorizontalScrollView al cambiar la altura o el foco)
    override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int = 0

    // sin la inercia del HorizontalScrollView: al soltar, settle() elige la ventana
    override fun fling(velocityX: Int) {}

    // cada ventana mide lo que la pantalla; se fija al medir (antes se pedía otra medida desde onSizeChanged y Android la
    // descartaba por llegar a media pasada: las ventanas podían quedar sin ancho hasta que otra cosa redibujara)
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        if (w > 0) for (i in 0 until row.childCount) row.getChildAt(i).layoutParams.let { if (it.width != w) it.width = w }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        log("tamaño ${oldw}x$oldh -> ${w}x$h scrollX=$scrollX")
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw) stopSlide()   // otro ancho (girar la pantalla): la animación iba a una posición que ya no existe
    }

    // después de cada acomodo (teclado, subtítulo, otro ancho), si nada la está moviendo, la ventana queda entera
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (!dragging && !settling && slide == null && width > 0 && scrollX != index * width) scrollTo(index * width, 0)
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
        val handled = super.dispatchTouchEvent(ev)
        // red de seguridad: si el gesto terminó (lo tomara quien lo tomara) y nada lo está acomodando, a una ventana entera
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) post { straighten() }
        return handled
    }

    // un gesto más vertical que horizontal es de la lista de adentro, no de este deslizador
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; gestureStart = index }
            MotionEvent.ACTION_MOVE -> if (abs(ev.y - downY) > abs(ev.x - downX)) return false
        }
        val take = super.onInterceptTouchEvent(ev)
        if (take && ev.actionMasked != MotionEvent.ACTION_DOWN) stopSlide()   // el dedo toma la ventana donde va
        return take
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val tracker = velocity ?: VelocityTracker.obtain().also { velocity = it }
        tracker.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> dragging = true
            MotionEvent.ACTION_MOVE -> { dragging = true; stopSlide() }
        }
        val handled = super.onTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            tracker.computeCurrentVelocity(1000)
            val vx = tracker.xVelocity
            tracker.recycle()
            velocity = null
            dragging = false
            val moved = if (ev.actionMasked == MotionEvent.ACTION_UP) downX - ev.x else 0f   // > 0: el dedo fue a la izquierda
            settling = true
            post { settling = false; settle(vx, moved) }
        }
        return handled
    }

    /** Al soltar: lo que recorrió el dedo (o un golpe rápido) decide si va a la siguiente, a la anterior o se queda. */
    private fun settle(vx: Float, moved: Float) {
        val w = width.takeIf { it > 0 } ?: return
        log("soltar desde=$gestureStart scrollX=$scrollX vx=${vx.toInt()} dedo=${moved.toInt()}")
        goTo(when {
            vx < -flingSpeed && moved > 0 -> gestureStart + 1   // el dedo fue rápido a la izquierda: la siguiente
            vx > flingSpeed && moved < 0 -> gestureStart - 1
            moved > w * 0.15f -> gestureStart + 1
            moved < -w * 0.15f -> gestureStart - 1
            else -> gestureStart
        })
    }

    /** Si quedó entre dos ventanas sin que nada la esté moviendo, termina de llegar a la suya. */
    private fun straighten() {
        val w = width.takeIf { it > 0 } ?: return
        if (dragging || settling || slide != null || scrollX == index * w) return
        log("a medias scrollX=$scrollX: vuelve a $index")
        goTo(index)
    }

    private fun stopSlide() {
        val s = slide ?: return
        slide = null
        s.cancel()
    }

    // TalkBack (y otros servicios) desplazan sin tocar la pantalla: la ventana actual se toma de donde quedó
    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        onScroll?.invoke()
        if (trace) { removeCallbacks(idle); postDelayed(idle, 600) }
        val w = width.takeIf { it > 0 } ?: return
        if (slide != null || dragging || l % w != 0) return
        val page = (l / w).coerceIn(0, pages.size - 1)
        if (page != index) { index = page; onPage(page) }
    }

    // TalkBack: «desplazar» va de una ventana entera a la siguiente
    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val step = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, android.R.id.accessibilityActionScrollRight -> 1
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, android.R.id.accessibilityActionScrollLeft -> -1
            else -> return super.performAccessibilityAction(action, arguments)
        }
        val target = index + step
        if (target !in pages.indices) return false
        goTo(target)
        return true
    }

    fun goTo(i: Int, smooth: Boolean = true) {
        val target = i.coerceIn(0, pages.size - 1)
        val changed = target != index
        log("ir a=$target desde=$index scrollX=$scrollX")
        index = target
        stopSlide()
        val w = width
        val end = target * w
        // con «Quitar animaciones» se salta directo
        if (smooth && w > 0 && scrollX != end && ValueAnimator.areAnimatorsEnabled()) {
            val from = scrollX
            slide = ValueAnimator.ofInt(from, end).apply {
                duration = (200 + 120 * (abs(end - from).toFloat() / w).coerceAtMost(1f)).toLong()   // 200 a 320 ms
                interpolator = ease
                addUpdateListener { if (slide === it) scrollTo(it.animatedValue as Int, 0) }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: Animator) {
                        if (slide !== a) return
                        slide = null
                        scrollTo(end, 0)
                    }
                })
                start()
            }
        } else scrollTo(end, 0)
        if (changed) onPage(target)
    }
}
