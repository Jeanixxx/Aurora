package com.aurora

import android.content.Context

/**
 * Tamaño de letra de Aurora (0.26): Normal, Grande o Muy grande, encima del tamaño que ya tenga el teléfono. 0.32: lo aplica el WebView de
 * la interfaz (textZoom), con un tope para que nada se corte.
 */
object TextScale {
    private val FACTORS = listOf(1.0f, 1.15f, 1.3f)
    private const val KEY = "text_scale"
    private const val MAX = 145

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE)

    fun level(ctx: Context): Int = prefs(ctx).getInt(KEY, 0).coerceIn(0, FACTORS.size - 1)
    fun set(ctx: Context, level: Int) { prefs(ctx).edit().putInt(KEY, level.coerceIn(0, FACTORS.size - 1)).apply() }

    /** El porcentaje para el WebView: [level] por el tamaño de letra del teléfono. */
    fun percent(level: Int, phone: Float): Int = Math.round(100 * FACTORS[level.coerceIn(0, FACTORS.size - 1)] * phone.coerceAtLeast(0.85f)).coerceAtMost(MAX)
    fun percent(ctx: Context) = percent(level(ctx), ctx.resources.configuration.fontScale)
}
