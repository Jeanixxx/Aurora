package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class TodayTextTest {
    @Test fun showsTodayAndTomorrowTasksAndMoney() {
        val lines = TodayText.lines(
            listOf("2026-12-11T18:00:00" to "Salir", "2026-12-12T09:00:00" to "Descanso"),
            listOf("chillers"), 3, 4950.0, "2026-12-11",
        )
        assertEquals(listOf("18:00  Salir", "Mañana 09:00  Descanso", "3 pendientes: chillers…", "Disponible $4,950.00"), lines)
    }

    @Test fun nothingToShowMeansNoCard() {
        assertEquals(emptyList<String>(), TodayText.lines(emptyList(), emptyList(), 0, null, "2026-12-11"))
        assertEquals(listOf("1 pendiente: a"), TodayText.lines(emptyList(), listOf("a"), 1, null, "2026-12-11"))
    }
}
