package com.aurora

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.35: cuándo se le pregunta al hub cuánto se puede gastar hoy, y qué respuesta se enseña. */
class GastoTest {
    private val hoy = "2026-12-30"
    private val min = 60_000L

    @After fun suelta() { Gasto.alCambiar = null }

    @Test fun laRespuestaPasaConSuDia() {
        val g = Gasto.lee("""{"today": 150.5, "until": "2027-01-05", "line": "Alcanza para 150 al día"}""", hoy)!!
        assertEquals(150.5, g.getDouble("today"), 0.0); assertEquals("2027-01-05", g.getString("until"))
        assertEquals("Alcanza para 150 al día", g.getString("line")); assertEquals(hoy, g.getString("day"))
    }

    @Test fun loQueNoSirveNoSeEnsena() {
        for (c in listOf("", "Not Found", """{"detail":"Not Found"}""", """{"today":null,"until":"2027-01-05"}""", """{"today":1,"until":""}""")) assertNull(c, Gasto.lee(c, hoy))
    }

    @Test fun loGuardadoSoloValeHoy() {
        val texto = Gasto.lee("""{"today":10,"until":"2027-01-05","line":""}""", hoy).toString()
        assertNotNull(Gasto.deHoy(texto, hoy))
        assertNull(Gasto.deHoy(texto, "2026-12-31")); assertNull(Gasto.deHoy(null, hoy)); assertNull(Gasto.deHoy("basura", hoy))
    }

    @Test fun preguntaUnaVezCada15Minutos() {
        val t = Gasto.Turno()
        assertTrue(t.toca(0, hoy))
        assertFalse("ya hay una en camino", t.toca(40 * min, hoy))
        t.llego(0, true)
        assertFalse(t.toca(14 * min, hoy)); assertTrue(t.toca(15 * min, hoy))
    }

    @Test fun trasAnotarEnAbacoOCambiarElDiaPreguntaYa() {
        val t = Gasto.Turno()
        t.toca(0, hoy); t.cambio(); t.llego(0, true)          // se anotó mientras la pregunta iba en camino: esa respuesta ya es vieja
        assertTrue(t.pendiente); assertTrue(t.toca(1, hoy)); t.llego(1, true)
        assertFalse(t.toca(2, hoy)); assertTrue(t.toca(3, "2026-12-31"))
    }

    @Test fun sinLlegarAlHubEsperaUnMinuto() {
        val t = Gasto.Turno()
        t.toca(0, hoy); t.llego(0, false)
        assertFalse(t.toca(min - 1, hoy)); assertTrue(t.toca(min, hoy))
    }

    @Test fun unaConsultaAAbacoHechaPorLaMismaPreguntaNoLaRepiteSinFin() {
        val t = Gasto.Turno()
        t.toca(0, hoy); t.cambio(seguro = false); t.llego(0, true)
        assertFalse(t.pendiente)
        t.cambio(seguro = false); assertTrue(t.pendiente)     // sin pregunta en camino sí cuenta
    }

    @Test fun soloLasOrdenesDeAbacoAvisan() {
        var n = 0
        Gasto.alCambiar = { n++ }
        Gasto.hecha("music", ""); Gasto.hecha("abaco", ""); Gasto.hecha("app_run", "filament"); assertEquals(0, n)
        Gasto.hecha("abaco_add", ""); Gasto.hecha("abaco_undo", ""); Gasto.hecha("app_run", "abaco"); assertEquals(3, n)
    }
}
