package com.aurora

import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La auditoría de contraste de la agenda (0.24) con los pares que de verdad usan sus pantallas, de día y de noche:
 * cada texto contra el fondo donde se pinta (tintes al 8–40 % sobre surface). Mínimo 4.5.
 */
class AgendaContrastTest {
    @After fun reset() = Palette.apply(false)

    /** Cada par: el texto y el fondo exactos de algún lugar de la agenda (ver AgendaPage y sus pestañas). */
    private fun pairs(): List<Pair<String, Pair<Int, Int>>> {
        val P = Palette
        fun t(c: Int, a: Float) = P.tint(c, a)
        return listOf(
            // tarjetas y filas en reposo (24 %) y presionadas o levantadas (34 %): texto principal y secundario
            "ink/lila .24" to (P.ink to t(P.lilac, .24f)), "mist/lila .24" to (P.mist to t(P.lilac, .24f)),
            "ink/menta .24" to (P.ink to t(P.mint, .24f)), "mist/menta .24" to (P.mist to t(P.mint, .24f)),
            "ink/rosa .24" to (P.ink to t(P.rose, .24f)), "mist/rosa .24" to (P.mist to t(P.rose, .24f)),
            "ink/durazno .24" to (P.ink to t(P.peach, .24f)), "mist/durazno .24" to (P.mist to t(P.peach, .24f)),
            "ink/lila .34" to (P.ink to t(P.lilac, .34f)), "ink/menta .34" to (P.ink to t(P.mint, .34f)), "ink/rosa .34" to (P.ink to t(P.rose, .34f)),
            // grupos y paneles con tinte suave
            "badText/rosa .14 (Sin marcar)" to (P.badText to t(P.rose, .14f)), "ink/rosa .14" to (P.ink to t(P.rose, .14f)),
            "mist/lila .08 (paneles)" to (P.mist to t(P.lilac, .08f)), "ink/lila .08" to (P.ink to t(P.lilac, .08f)),
            "mist/lila .10 (Elige una prioridad)" to (P.mist to t(P.lilac, .10f)),
            "ink/lila .12 (segmentado, hoy)" to (P.ink to t(P.lilac, .12f)), "mist/lila .12" to (P.mist to t(P.lilac, .12f)),
            "lilacInk/lila .12" to (P.lilacInk to t(P.lilac, .12f)),
            "ink/lila .16 (semana hoy)" to (P.ink to t(P.lilac, .16f)), "mist/lila .16" to (P.mist to t(P.lilac, .16f)),
            "lilacInk/lila .16" to (P.lilacInk to t(P.lilac, .16f)),
            "ink/mist .10 (por hacer)" to (P.ink to t(P.mist, .10f)), "mist/mist .10" to (P.mist to t(P.mist, .10f)),
            "badText/lila .10 (3/3 en curso)" to (P.badText to t(P.lilac, .10f)),
            "ink/menta .10 (hecho)" to (P.ink to t(P.mint, .10f)), "mist/menta .10" to (P.mist to t(P.mint, .10f)),
            "ink/rosa .30 (vencido, día con vencido)" to (P.ink to t(P.rose, .30f)), "ink/rosa .30 (Ver ›)" to (P.ink to t(P.rose, .30f)),
            "ink/menta .30 (día elegido)" to (P.ink to t(P.mint, .30f)),
            "ink/lila .30 (barra)" to (P.ink to t(P.lilac, .30f)),
            "ink/durazno .40 (sin conexión)" to (P.ink to t(P.peach, .40f)),
            "ink/rosa .18 (Borrar)" to (P.badText to t(P.rose, .18f)),
            // rellenos de color y tinta
            "onAccent/lila (+, hoy, chip elegido)" to (P.onAccent to P.lilac), "onAccent/menta" to (P.onAccent to P.mint),
            "onAccent/rosa (papelera, borrar)" to (P.onAccent to P.rose), "onInk/ink (aviso, botón principal)" to (P.onInk to P.ink),
            "lilacInk/surface" to (P.lilacInk to P.surface), "lilacInk/paper" to (P.lilacInk to P.paper),
            "mist/surface" to (P.mist to P.surface), "badText/surface" to (P.badText to P.surface), "ink/surface" to (P.ink to P.surface),
        )
    }

    private fun check(dark: Boolean) {
        Palette.apply(dark)
        val bad = pairs().map { (n, p) -> n to Contrast.ratio(p.first, p.second) }.filter { it.second < 4.5 }
        assertTrue("${if (dark) "oscuro" else "claro"}: ${bad.joinToString { "${it.first} = ${"%.2f".format(it.second)}" }}", bad.isEmpty())
    }

    @Test fun lightScreensPass() = check(false)
    @Test fun darkScreensPass() = check(true)
}
