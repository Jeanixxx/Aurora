package com.aurora

import android.content.Context

/**
 * Tamaño de letra de Aurora (0.26): Normal, Grande o Muy grande, encima del tamaño que ya tenga el teléfono. Se aplica a toda
 * la app al abrirla (MainActivity.attachBaseContext), así cada texto crece igual sin tocar cada pantalla.
 */
object TextScale {
    val LEVELS = listOf("Normal" to 1.0f, "Grande" to 1.15f, "Muy grande" to 1.3f)

    fun level(ctx: Context): Int = TODO()
    fun set(ctx: Context, level: Int): Unit = TODO()

    /** El contexto con la letra ya agrandada (o el mismo, si es Normal). */
    fun wrap(base: Context): Context = TODO()
}
