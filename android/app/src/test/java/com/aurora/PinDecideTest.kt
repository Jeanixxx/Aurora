package com.aurora

import com.aurora.AjustesTelefono.Estado
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.35: cuándo se desbloquea el teléfono. Se recorren todas las combinaciones: solo una sirve. */
class PinDecideTest {
    private val suyos = Audifono("Audífonos de prueba", "AA:BB:CC:DD:EE:01")
    private val otros = Audifono("Bocina", "AA:BB:CC:DD:EE:02")
    private val bien = PinDecide.Situacion("music", encendido = true, intentoSinCerrar = false, bloqueado = true, enLlamada = false, puedeAbrir = true,
        fijado = suyos, conectados = listOf(suyos), shizuku = Estado.LISTO)

    @Test fun desbloqueaSoloSiTodoSeCumple_enLasMilesDeCombinaciones() {
        val si = listOf(true, false)
        var total = 0; var abre = 0
        for (orden in listOf("music", "open_app", "navigate", "call", "media", "reply", "ajuste", "abaco_add", "app_run", "speak", ""))
        for (enc in si) for (int in si) for (blo in si) for (lla in si) for (pue in si) for (fij in listOf(suyos, null))
        for (con in listOf(emptyList(), listOf(suyos), listOf(otros), listOf(otros, suyos), listOf(suyos.copy(direccion = "")))) for (shi in Estado.values()) {
            val s = PinDecide.Situacion(orden, enc, int, blo, lla, pue, fij, con, shi)
            val debe = orden in setOf("music", "open_app", "navigate", "call") && enc && !int && blo && !lla && pue && fij != null && suyos in con && shi == Estado.LISTO
            total++; if (debe) abre++
            assertEquals("$s", debe, PinDecide.decide(s) == PinDecide.Que.Desbloquea)
        }
        assertEquals(11 * 32 * 2 * 5 * 4, total); assertEquals(4 * 2, abre)
    }

    @Test fun apagadaOYaDesbloqueadoNoCambiaNada() {
        assertEquals(PinDecide.Que.Sigue(), PinDecide.decide(bien.copy(encendido = false)))
        assertEquals(PinDecide.Que.Sigue(), PinDecide.decide(bien.copy(bloqueado = false)))
        assertEquals(PinDecide.Que.Sigue(), PinDecide.decide(bien.copy(orden = "reply")))
    }

    @Test fun sinSusAudifonosLaOrdenSigueComoSiempreYDicePorQue() {
        assertTrue((PinDecide.decide(bien.copy(conectados = emptyList())) as PinDecide.Que.Sigue).porque!!.contains("no están conectados"))
        assertTrue((PinDecide.decide(bien.copy(conectados = listOf(otros))) as PinDecide.Que.Sigue).porque!!.contains(suyos.nombre))
    }

    @Test fun unNombreCopiadoNoBasta() {
        assertFalse(PinDecide.mismo(suyos, Audifono(suyos.nombre, otros.direccion)))
        assertFalse(PinDecide.mismo(suyos, Audifono(suyos.nombre, "")))
        assertTrue(PinDecide.mismo(suyos, suyos.copy(direccion = suyos.direccion.lowercase())))
    }

    @Test fun sinShizukuNoSeHaceNadaYSeDice() {
        for (e in Estado.values().filter { it != Estado.LISTO }) assertTrue((PinDecide.decide(bien.copy(shizuku = e)) as PinDecide.Que.Detente).porque.contains("Shizuku"))
    }

    @Test fun trasUnIntentoSinCerrarSeApagaYNoSeRepite() = assertTrue(PinDecide.decide(bien.copy(intentoSinCerrar = true)) is PinDecide.Que.Apaga)

    @Test fun soloSeEnciendeConUnosAudifonosYShizuku() {
        assertNull(PinDecide.faltaParaEncender(true, listOf(suyos, suyos), Estado.LISTO))   // salen dos veces: música y llamadas
        assertTrue(PinDecide.faltaParaEncender(true, listOf(suyos, otros), Estado.LISTO)!!.contains("2"))
        listOf(PinDecide.faltaParaEncender(false, listOf(suyos), Estado.LISTO), PinDecide.faltaParaEncender(true, emptyList(), Estado.LISTO),
               PinDecide.faltaParaEncender(true, listOf(suyos), Estado.APAGADO)).forEach { assertTrue(it != null) }
    }

    @Test fun elPinSonSoloNumerosYNingunMotivoLoRepite() {
        assertNull(PinDecide.problemaDelPin("4821", "4821"))
        for ((a, b) in listOf("" to "", "123" to "123", "4821" to "4822", "48a1" to "48a1", "4821;reboot" to "4821;reboot", "4 21" to "4 21", "٤٨٢١" to "٤٨٢١", "1".repeat(17) to "1".repeat(17))) {
            val m = PinDecide.problemaDelPin(a, b)
            assertTrue("$a", m != null); if (a.length > 2) assertFalse(m!!.contains(a))
        }
    }

    @Test fun sabeSiLasTeclasLleganALaPantallaDeBloqueo() {
        val f = { s: String -> PinDecide.foco(s) }
        assertTrue(PinDecide.esCandado(f("  mCurrentFocus=null\n  mCurrentFocus=Window{4b1c9d2 u0 NotificationShade}\n")))
        assertTrue(PinDecide.esCandado(f("mCurrentFocus=Window{4b1c9d2 u0 StatusBar}")))
        val app = f("mCurrentFocus=Window{1a2b3c u0 com.musica/com.musica.Principal}")
        assertFalse(PinDecide.esCandado(app)); assertTrue(PinDecide.esApp(app, "com.aurora", "com.inicio"))
        assertFalse(PinDecide.esApp(f("mCurrentFocus=Window{1 u0 com.aurora/com.aurora.CarActivity}"), "com.aurora", "com.inicio"))
        assertFalse(PinDecide.esApp(f("mCurrentFocus=Window{1 u0 com.inicio/.Inicio}"), "com.aurora", "com.inicio"))
        for (raro in listOf("", "mCurrentFocus=null", "otra cosa")) { assertNull(f(raro)); assertFalse(PinDecide.esCandado(f(raro))) }
        assertNull(PinDecide.foco(null))
    }

    @Test fun laNotaNoRompeLoQueElHubLee() {
        assertEquals("ok, nota", PinDecide.conNota("ok", "nota"))
        assertEquals("ok, nota|nombre=Ana", PinDecide.conNota("ok|nombre=Ana", "nota"))
        assertEquals("ok, abrí el marcador: toca llamar. nota|nombre=Ana", PinDecide.conNota("ok, abrí el marcador: toca llamar|nombre=Ana", "nota"))
    }

    @Test fun laFilaDiceComoEsta() {
        assertEquals("wait", PinDecide.fila(false, null, "", Estado.LISTO).first)
        assertTrue(PinDecide.fila(true, suyos, "", Estado.LISTO).second.contains(suyos.nombre))
        assertEquals("warn", PinDecide.fila(true, suyos, "", Estado.APAGADO).first)
        assertEquals("warn" to "se apagó", PinDecide.fila(false, null, "se apagó", Estado.LISTO))
    }
}
