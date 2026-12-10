package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class LearnedTextTest {
    @Test fun countAgrees() { assertEquals("1 cosa", LearnedText.count(1)); assertEquals("7 cosas", LearnedText.count(7)) }
    @Test fun confirmationSaysHowMuchIsLost() = assertEquals("¿Borrar 3 cosas? No se puede deshacer.", LearnedText.confirmAll(3))
    @Test fun statusCoversEmptyAndUnreachable() {
        assertEquals("Aún no sé nada de ti", LearnedText.status(0))
        assertEquals("Sé 2 cosas de ti. Tócalo para verlas", LearnedText.status(2))
        assertEquals("No pude consultar el hub", LearnedText.status(0, serverReachable = false))
    }
}
