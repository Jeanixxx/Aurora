package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** La hora que escribes al crear («a las 5», «18:30», «en 10 min») se ofrece ya elegida (0.24.1). */
class AgendaTimeTextTest {
    private val today = "2026-12-19"
    private fun at(text: String, now: String) = Agenda.timeIn(text, today, Agenda.mins(now))

    @Test fun sinHoraEsNull() = assertNull(at("comprar pan", "15:00"))

    @Test fun enMinutosYHoras() {
        assertEquals(today to "15:10", at("llamar en 10 min", "15:00"))
        assertEquals(today to "17:00", at("salir en 2 horas", "15:00"))
        assertEquals("2026-12-20" to "00:30", at("dormir en 1 hora", "23:30"))
    }

    @Test fun relojDeVeinticuatroHoras() {
        assertEquals(today to "18:30", at("junta 18:30", "09:00"))
        assertEquals("2026-12-20" to "08:00", at("tren 08:00", "09:00"))
    }

    @Test fun amPmYDeLaTarde() {
        assertEquals(today to "17:00", at("pagar a las 5 pm", "09:00"))
        assertEquals(today to "17:00", at("llamar a mamá a las 5 de la tarde", "09:00"))
        assertEquals("2026-12-20" to "07:00", at("correr a las 7 de la mañana", "09:00"))
    }

    @Test fun sinMarcaEsLaProximaVez() {
        assertEquals(today to "17:00", at("llamar a mamá a las 5", "15:00"))
        assertEquals(today to "07:00", at("café a las 7", "06:00"))
        assertEquals(today to "19:00", at("cena a las 7", "15:00"))
    }

    @Test fun mananaYPasadoManana() {
        assertEquals("2026-12-20" to "09:00", at("mañana a las 9 dentista", "08:00"))
        assertEquals("2026-12-21" to "18:00", at("pasado mañana a las 18:00", "08:00"))
    }

    @Test fun horaImposibleEsNull() = assertNull(at("a las 25", "08:00"))
}
