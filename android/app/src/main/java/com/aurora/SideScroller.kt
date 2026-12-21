package com.aurora

import android.content.Context
import android.view.MotionEvent
import android.widget.HorizontalScrollView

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

    fun current(): Int = TODO()
    fun goTo(index: Int, animate: Boolean = true): Unit = TODO()
}
