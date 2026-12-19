package com.aurora

import kotlin.math.pow

/**
 * Paleta «alba» (clara) y su gemela nocturna. Los colores de la aurora (menta, lila, rosa, durazno) son los mismos
 * de día y de noche; lo que cambia es el papel, la tinta y las superficies. Se elige al abrir cada pantalla según
 * el modo del teléfono. Sin Android para poder verificar el contraste en la JVM.
 */
object Palette {
    var dark = false
        private set

    fun apply(isDark: Boolean) { dark = isDark }

    private fun pick(light: Long, night: Long) = (if (dark) night else light).toInt()

    val paper get() = pick(0xFFFBF8FF, 0xFF14111F)      // fondo arriba
    val dawn get() = pick(0xFFFFF3EE, 0xFF211736)       // fondo abajo (cálido de día, ciruela de noche)
    val ink get() = pick(0xFF2A2340, 0xFFF3EEFF)        // texto principal
    val mist get() = pick(0xFF5C5778, 0xFFC8C2E0)       // texto secundario (0.24: más oscuro de día y más claro de noche: legible sobre los tintes)
    val line get() = pick(0xFFECE5F6, 0xFF30284A)       // bordes finos
    val bubble get() = pick(0xFFF0EAFF, 0xFF2E2650)     // tu mensaje
    val surface get() = pick(0xFFFFFFFF, 0xFF1E1930)    // tarjetas, campos y atajos
    val onInk get() = pick(0xFFFFFFFF, 0xFF14111F)      // texto sobre un botón de tinta
    val orbCore get() = pick(0xFFFFFFFF, 0xFF3A3060)    // el centro de la perla
    val warnText get() = pick(0xFF975800, 0xFFF2B45E)   // estados en texto pequeño (contraste AA)
    val badText get() = pick(0xFFC0394A, 0xFFFF8F9A)
    val lilacInk get() = pick(0xFF5E49CC, 0xFFB3A3FF)   // glifos lila (flechas, «+») sobre fondo claro: el lila de relleno no llega a 4.5
    val glowAlpha get() = if (dark) 105 else 120        // intensidad de los destellos de fondo

    val mint = 0xFF5ED9B8.toInt()
    val lilac = 0xFF9B87F5.toInt()
    val rose = 0xFFFF8DBE.toInt()
    val peach = 0xFFFFC4A3.toInt()
    val ok = 0xFF2FB58A.toInt()
    val warn = 0xFFE39A2D.toInt()
    val bad = 0xFFE0525E.toInt()
    val onAccent = 0xFF1B1530.toInt()                   // texto sobre rellenos menta, rosa y lila (igual de día y de noche)

    /** Tinte de tarjeta: [color] mezclado [amount] sobre [base] (0.24 sobre surface de reposo; 0.30–0.38 al tocar). */
    fun blend(color: Int, base: Int, amount: Float): Int {
        fun ch(c: Int, s: Int) = (((c shr s) and 255) * amount + ((base shr s) and 255) * (1 - amount) + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(color, 16) shl 16) or (ch(color, 8) shl 8) or ch(color, 0)
    }

    fun tint(color: Int, amount: Float = 0.24f) = blend(color, surface, amount)

    fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
}

/** Razón de contraste WCAG entre dos colores (4.5 o más = legible para texto normal). */
object Contrast {
    private fun channel(v: Int): Double {
        val c = v / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Int) =
        0.2126 * channel((color shr 16) and 255) + 0.7152 * channel((color shr 8) and 255) + 0.0722 * channel(color and 255)

    fun ratio(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }
}
