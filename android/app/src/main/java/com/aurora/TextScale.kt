package com.aurora

import android.content.Context
import android.content.res.Configuration

/**
 * Tamaño de letra de Aurora (0.26): Normal, Grande o Muy grande, encima del tamaño que ya tenga el teléfono. Se aplica a toda
 * la app al abrirla (MainActivity.attachBaseContext), así cada texto crece igual sin tocar cada pantalla.
 */
object TextScale {
    val LEVELS = listOf("Normal" to 1.0f, "Grande" to 1.15f, "Muy grande" to 1.3f)
    private const val KEY = "text_scale"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE)

    fun level(ctx: Context): Int = prefs(ctx).getInt(KEY, 0).coerceIn(0, LEVELS.size - 1)
    fun set(ctx: Context, level: Int) { prefs(ctx).edit().putInt(KEY, level.coerceIn(0, LEVELS.size - 1)).apply() }

    /** El contexto con la letra ya agrandada (o el mismo, si es Normal). */
    fun wrap(base: Context): Context {
        val factor = LEVELS[level(base)].second
        if (factor == 1.0f) return base
        val conf = Configuration(base.resources.configuration)
        conf.fontScale = conf.fontScale * factor
        return base.createConfigurationContext(conf)
    }
}
