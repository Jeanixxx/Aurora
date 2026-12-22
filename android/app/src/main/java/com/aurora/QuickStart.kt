package com.aurora

import android.content.Context

/**
 * 0.28: atajos al mantener presionado el ícono de Aurora: «Háblale» (abre escuchando), «Escríbele» (abre con el teclado)
 * y «Compras» (la lista). Se publican al abrir la app; no piden permisos.
 */
object QuickStart {
    const val EXTRA_TYPE = "aurora_type"
    const val EXTRA_OPEN = "aurora_open"   // «compras»

    fun publish(ctx: Context) { TODO() }
}
