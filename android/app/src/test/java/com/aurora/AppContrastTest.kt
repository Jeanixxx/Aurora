package com.aurora

import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contraste de lo que queda fuera de la Agenda (0.24.1): el chat, la barra de escribir, los puntos de ventana, la papelera
 * y Hoy, de día y de noche. Los colores con transparencia se mezclan sobre su fondo real. Texto: 4.5; íconos y puntos: 3.
 */
class AppContrastTest {
    @After fun reset() = Palette.apply(false)

    private fun over(fg: Int, a: Float, bg: Int) = Palette.blend(fg, bg, a)

    private fun pairs(): List<Triple<String, Pair<Int, Int>, Double>> {
        val P = Palette
        val roseRow = P.tint(P.rose, 0.14f)
        return listOf(
            Triple("respuesta anterior (72 %)", over(P.ink, .72f, P.dawn) to P.dawn, 4.5),
            Triple("línea que Aurora dice", P.lilacInk to P.dawn, 4.5),
            Triple("líneas por venir", P.mist to P.dawn, 4.5),
            Triple("flecha de enviar / lila", P.onAccent to P.lilac, 3.0),
            Triple("flecha de enviar / rosa", P.onAccent to P.rose, 3.0),
            Triple("micrófono escuchando", P.badText to P.bubble, 3.0),
            Triple("punto de ventana inactivo", over(P.mist, 190 / 255f, P.paper) to P.paper, 3.0),
            Triple("papelera activa", P.onAccent to P.blend(P.rose, P.bad, .55f), 4.5),
            Triple("Hoy: fecha del vencido", P.badText to roseRow, 4.5),
            Triple("Hoy: texto del vencido", P.ink to roseRow, 4.5),
            Triple("Hoy: botón Hecho", P.ink to over(P.mint, 70 / 255f, roseRow), 4.5),
        )
    }

    private fun check(dark: Boolean) {
        Palette.apply(dark)
        val bad = pairs().map { (n, p, min) -> Triple(n, Contrast.ratio(p.first, p.second), min) }.filter { it.second < it.third }
        assertTrue("${if (dark) "oscuro" else "claro"}: ${bad.joinToString { "${it.first} = ${"%.2f".format(it.second)}" }}", bad.isEmpty())
    }

    @Test fun lightPasses() = check(false)
    @Test fun darkPasses() = check(true)
}
