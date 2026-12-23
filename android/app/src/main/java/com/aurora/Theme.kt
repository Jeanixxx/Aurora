package com.aurora

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.view.Window

/**
 * Elige la paleta de lo que Android dibuja sin la interfaz (la pantalla del modo coche y las barras del sistema). Por omisión, «Aurora
 * boreal»: siempre de noche. En «Tú y Aurora» se cambia a día o a «Auto» (como el teléfono).
 */
fun Palette.follow(ctx: Context) = apply(Look.dark(ctx))

/** La apariencia elegida: «aurora» (noche, por omisión), «day» (día, 0.32) o «phone» (como el teléfono). */
object Look {
    private const val KEY = "look"
    private val NAMES = mapOf("noche" to "aurora", "dia" to "day", "auto" to "phone")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE)

    /** Como la nombra la interfaz: noche, dia o auto. */
    fun name(ctx: Context): String { val v = prefs(ctx).getString(KEY, "aurora"); return NAMES.entries.firstOrNull { it.value == v }?.key ?: "noche" }
    fun set(ctx: Context, name: String) { prefs(ctx).edit().putString(KEY, NAMES[name] ?: "aurora").apply() }

    fun dark(ctx: Context): Boolean = when (name(ctx)) {
        "dia" -> false
        "auto" -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        else -> true
    }
}

/** Las barras del sistema dejan ver el fondo; sus íconos se leen sobre él. */
fun Window.paintBars() {
    statusBarColor = 0
    navigationBarColor = 0
    if (android.os.Build.VERSION.SDK_INT >= 29) isNavigationBarContrastEnforced = false
    val light = if (Palette.dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    @Suppress("DEPRECATION")
    decorView.systemUiVisibility = (decorView.systemUiVisibility and
        (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR).inv()) or light
}
