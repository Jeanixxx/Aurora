package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class TodayTextTest {
    private val today = "2026-12-11"
    private val full = TodayData(
        reminders = listOf("2026-12-11T18:00:00" to "Salir", "2026-12-12T09:00:00" to "Descanso"),
        agenda = listOf(AgendaEvent("Junta", "2026-12-11T10:00", false, "Planta")),
        tasks = listOf("chillers"), taskCount = 3, unread = listOf("Ana: hola"), unreadCount = 2,
        notes = listOf("11/12/2026: filtro"), done = listOf("09:00 Abrí Spotify"), available = 4950.0,
    )

    @Test fun theShortViewHasWhatIsNext() {
        assertEquals(
            listOf("18:00  Salir", "Mañana 09:00  Descanso", "10:00  Junta (Planta)", "3 pendientes: chillers…",
                "2 notificaciones sin leer", "Disponible $4,950.00"),
            TodayText.summary(full, today),
        )
    }

    @Test fun theFullViewHasOneBlockPerThing() {
        val blocks = TodayText.blocks(full, today)
        assertEquals(listOf("Agenda", "Recordatorios", "Pendientes", "Sin leer", "Notas", "Lo que hice hoy", "Dinero"), blocks.map { it.title })
        assertEquals(listOf("chillers", "y 2 más"), blocks.first { it.title == "Pendientes" }.lines)
        assertEquals(listOf("Ana: hola", "y 1 más"), blocks.first { it.title == "Sin leer" }.lines)
    }

    @Test fun emptyBlocksAreLeftOutAndNothingMeansNoCard() {
        assertEquals(emptyList<String>(), TodayText.summary(TodayData(), today))
        assertEquals(emptyList<TodayBlock>(), TodayText.blocks(TodayData(), today))
        val one = TodayData(tasks = listOf("a"), taskCount = 1)
        assertEquals(listOf("1 pendiente: a"), TodayText.summary(one, today))
        assertEquals(listOf("Pendientes"), TodayText.blocks(one, today).map { it.title })
    }
}
