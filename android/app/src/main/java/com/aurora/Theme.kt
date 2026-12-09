package com.aurora

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Paleta «alba»: un blanco luminoso con un toque lila, tinta ciruela en lugar de negro, y los colores de la aurora
 * en pastel. Solo la esfera lleva color fuerte; todo lo demás se queda quieto y callado.
 */
object Palette {
    val paper = 0xFFFBF8FF.toInt()   // fondo arriba (frío)
    val dawn = 0xFFFFF3EE.toInt()    // fondo abajo (cálido, como el primer sol)
    val ink = 0xFF2A2340.toInt()     // texto principal
    val mist = 0xFF6F6A8A.toInt()    // texto secundario (contraste AA sobre el fondo)
    val line = 0xFFECE5F6.toInt()    // bordes finos
    val bubble = 0xFFF0EAFF.toInt()  // tu mensaje
    val mint = 0xFF5ED9B8.toInt()
    val lilac = 0xFF9B87F5.toInt()
    val rose = 0xFFFF8DBE.toInt()
    val peach = 0xFFFFC4A3.toInt()
    val ok = 0xFF2FB58A.toInt()
    val warn = 0xFFE39A2D.toInt()
    val bad = 0xFFE0525E.toInt()
    val warnText = 0xFFA86400.toInt()   // versiones oscuras para texto pequeño (el contraste AA no alcanza con los claros)
    val badText = 0xFFC0394A.toInt()

    fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
}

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

    /** Superficie blanca con borde fino y una sombra apenas perceptible. */
    fun card(radius: Int) = fill(0xF5FFFFFF.toInt(), radius, Palette.line)

    fun lift(v: android.view.View, depth: Int = 3) {
        v.elevation = dp(depth).toFloat()
        if (android.os.Build.VERSION.SDK_INT >= 28) v.outlineSpotShadowColor = Palette.alpha(Palette.lilac, 90)
    }

    fun field(hint: String, value: String) = EditText(ctx).apply {
        this.hint = hint
        setText(value)
        setSingleLine(true)
        setTextColor(Palette.ink)
        setHintTextColor(Palette.mist)
        textSize = 15f
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = fill(0xFFFFFFFF.toInt(), 14, Palette.line)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
    }

    /** Botón de formulario. El principal va en tinta ciruela; los demás, en un tinte suave del color. */
    fun button(label: String, accent: Int, primary: Boolean = false, onClick: () -> Unit) = TextView(ctx).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        typeface = medium
        setTextColor(if (primary) 0xFFFFFFFF.toInt() else Palette.ink)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = if (primary) fill(Palette.ink, 16) else fill(Palette.alpha(accent, 70), 16)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
        setOnClickListener { onClick() }
    }
}
