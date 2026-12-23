package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarScreenTest {
    @Test fun itOnlySaysItListensWhileItDoes() {
        assertTrue(CarScreen.symbolVisible(CarState.LISTENING))
        for (s in listOf(CarState.WAITING, CarState.THINKING, CarState.SPEAKING, CarState.STOPPED)) assertFalse(CarScreen.symbolVisible(s))
    }

    @Test fun labelsAndOrbFollowTheState() {
        assertEquals("Lo escucho", CarScreen.phrase(CarState.LISTENING, "", "algo anterior"))
        assertEquals("Diga «Aurora».", CarScreen.phrase(CarState.WAITING, "", "algo anterior"))
        // al hablar, la respuesta en curso y no la anterior
        assertEquals("En diez minutos.", CarScreen.phrase(CarState.SPEAKING, "En diez minutos.", "algo anterior"))
        assertEquals("algo anterior", CarScreen.phrase(CarState.SPEAKING, "", "algo anterior"))
        assertEquals(OrbState.THINKING, CarScreen.orb(CarState.THINKING))
        assertEquals(OrbState.IDLE, CarScreen.orb(CarState.WAITING))
    }
}
