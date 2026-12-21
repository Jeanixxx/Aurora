package com.aurora

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import kotlin.math.abs

/**
 * Contenedor horizontal que se queda con los gestos de lado sin quitarle el vertical a la lista, y que suelta el gesto en su
 * orilla para que el deslizador de ventanas siga funcionando (0.24.2, antes dentro de AgendaTab). 0.26: también lo usa Hoy,
 * y con [page] se detiene en cada tarjeta, como un carrusel.
 */
open class SideScroller(ctx: Context) : HorizontalScrollView(ctx) {
    /** Ancho de una tarjeta con su margen, en píxeles. 0: se desliza libre (tablero, filtros). */
    var page = 0

    /** La tarjeta que quedó al frente (carrusel). */
    var onPage: ((Int) -> Unit)? = null

    private var x0 = 0f; private var y0 = 0f; private var mine = false
    private var gone = false   // soltó el gesto de lado: el resto es del deslizador de ventanas
    private var flung = false
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    init { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }

    private fun hold(on: Boolean) { mine = on; parent?.requestDisallowInterceptTouchEvent(on) }

    private fun cancelInside(e: MotionEvent) {
        val c = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
        super.dispatchTouchEvent(c)
        c.recycle()
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        // decidir aquí, antes que nada: onInterceptTouchEvent deja de llamarse cuando este ya arrastra
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; gone = false; flung = false; hold(true) }
            MotionEvent.ACTION_MOVE -> {
                if (gone) return true
                if (mine) {
                    val dx = e.x - x0; val dy = e.y - y0
                    if (abs(dy) > abs(dx) + 4) hold(false)
                    else if (abs(dx) > slop && !canScrollHorizontally(if (dx < 0) 1 else -1)) {
                        // sin esto, el propio HorizontalScrollView vuelve a pedir el gesto al empezar a arrastrar
                        hold(false); gone = true; cancelInside(e); return true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mine = false
                if (gone) { gone = false; return true }
            }
        }
        return super.dispatchTouchEvent(e)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val handled = super.onTouchEvent(e)
        // soltar sin impulso: se acomoda en la tarjeta más cercana (con impulso lo hace fling)
        if (page > 0 && !flung && (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL)) post { goTo(nearest()) }
        return handled
    }

    override fun fling(velocityX: Int) {
        if (page <= 0) { super.fling(velocityX); return }
        flung = true
        val base = scrollX / page
        goTo(if (velocityX > 0) base + 1 else if (velocityX < 0) base else nearest())
    }

    private fun count(): Int = (getChildAt(0) as? ViewGroup)?.childCount ?: 0

    private fun nearest(): Int = if (page <= 0) 0 else ((scrollX + page / 2) / page).coerceIn(0, maxOf(0, count() - 1))

    fun current(): Int = nearest()

    fun goTo(index: Int, animate: Boolean = true) {
        if (page <= 0) return
        val i = index.coerceIn(0, maxOf(0, count() - 1))
        if (animate && android.animation.ValueAnimator.areAnimatorsEnabled()) smoothScrollTo(i * page, 0) else scrollTo(i * page, 0)
        onPage?.invoke(i)
    }
}
