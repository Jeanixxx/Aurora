package com.aurora

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.view.Window
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Piezas de interfaz compartidas, para que ninguna pantalla invente su propio estilo. */
class Ui(private val ctx: Context) {
    fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    val light: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val serif: Typeface = Typeface.create("serif", Typeface.NORMAL)

    fun fill(color: Int, radius: Int, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (strokeColor != 0) setStroke(dp(1), strokeColor)
    }

    /** Superficie con anillo de 1 dp (tinta al 7 %), la misma de la Agenda (0.24.1: un solo estilo de tarjeta). */
    fun card(radius: Int = 16) = fill(Palette.alpha(Palette.surface, 0xF5), radius, Palette.alpha(Palette.ink, 18))

    fun lift(v: View, depth: Int = 3) {
        v.elevation = dp(depth).toFloat()
        if (android.os.Build.VERSION.SDK_INT >= 28) v.outlineSpotShadowColor = Palette.alpha(Palette.lilac, 90)
    }

    fun field(hint: String, value: String) = EditText(ctx).apply {
        minHeight = dp(48)
        this.hint = hint
        setText(value)
        setSingleLine(true)
        setTextColor(Palette.ink)
        setHintTextColor(Palette.mist)
        textSize = 15f
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = fill(Palette.surface, 12, Palette.alpha(Palette.ink, 18))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
    }

    /** Botón de formulario. El principal va en tinta ciruela; los demás, en un tinte suave del color. */
    /** [inRow]: va junto a un texto en una fila; mide lo que su palabra (a todo lo ancho dejaría el texto en cero). */
    fun button(label: String, accent: Int, primary: Boolean = false, inRow: Boolean = false, onClick: () -> Unit) = TextView(ctx).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        typeface = medium
        setTextColor(if (primary) Palette.onInk else Palette.ink)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = if (primary) fill(Palette.ink, 16) else fill(Palette.alpha(accent, 70), 16)
        minHeight = dp(48)
        layoutParams = if (inRow) LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) }
                       else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
        setOnClickListener { onClick() }
    }
}

/**
 * Elige la paleta. Por omisión, «Aurora boreal»: siempre de noche, con los destellos a la vista. En Conexiones se puede
 * cambiar a «Como el teléfono» (claro u oscuro según el modo del sistema). Se llama al abrir cada pantalla, antes de construirla.
 */
fun Palette.follow(ctx: Context) {
    val phoneDark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    apply(Look.aurora(ctx) || phoneDark)
}

/** La apariencia elegida: «aurora» (noche boreal, por omisión) o «phone» (como el teléfono). */
object Look {
    private const val KEY = "look"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE)
    fun aurora(ctx: Context) = prefs(ctx).getString(KEY, "aurora") != "phone"
    fun set(ctx: Context, aurora: Boolean) { prefs(ctx).edit().putString(KEY, if (aurora) "aurora" else "phone").apply() }
}

/** Barras del sistema con el color del fondo y los íconos legibles sobre él. */
fun Window.paintBars() {
    statusBarColor = Palette.paper
    navigationBarColor = Palette.dawn
    val light = if (Palette.dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    decorView.systemUiVisibility = (decorView.systemUiVisibility and
        (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR).inv()) or light
}
