package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTextTest {
    @Test fun eachSentenceIsALine() {
        assertEquals(listOf("Listo.", "Lo anoté en tus pendientes.", "¿Algo más?"), LyricsText.lines("Listo. Lo anoté en tus pendientes.\n¿Algo más?"))
    }

    @Test fun longSentencesBreakAtACommaNeverMidWord() {
        val long = "Hoy tienes una junta de mantenimiento en la planta a las cuatro de la tarde, y después una llamada con el proveedor de refacciones."
        val lines = LyricsText.lines(long)
        assertTrue(lines.size >= 2 && lines.all { it.length <= 70 })
        assertEquals(long.replace(" ", ""), lines.joinToString("").replace(" ", ""))
    }

    @Test fun emptyTextHasNoLinesAndTimesAreBounded() {
        assertEquals(emptyList<String>(), LyricsText.lines("  \n "))
        assertEquals(800L, LyricsText.millis("Ok."))
        assertEquals(4200L, LyricsText.millis("x".repeat(500)))
    }

    @Test fun abbreviationsAndListNumbersDoNotBreakTheLine() {
        assertEquals(listOf("Tienes cita a las 3 p. m. con el Dr. López."), LyricsText.lines("Tienes cita a las 3 p. m. con el Dr. López."))
        assertEquals(listOf("1. Comprar leche", "2. Pan"), LyricsText.lines("1. Comprar leche\n2. Pan"))
        assertEquals(listOf("Listo.", "¿Algo más?"), LyricsText.lines("Listo. ¿Algo más?"))
    }

    @Test fun readingIsFasterThanSpeaking() {
        val line = "Lo anoté en tus pendientes de hoy."
        assertTrue(LyricsText.millis(line, reading = true) < LyricsText.millis(line))
    }
}
