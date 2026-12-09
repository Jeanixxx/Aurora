package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarScreenTest {
    @Test fun bigSymbolOnlyWhileListening() {
        assertTrue(CarScreen.symbolVisible(CarState.LISTENING))
        for (s in listOf(CarState.WAITING, CarState.THINKING, CarState.SPEAKING, CarState.STOPPED)) assertFalse(CarScreen.symbolVisible(s))
    }

    @Test fun labelsAndOrbFollowTheState() {
        assertEquals("Te escucho", CarScreen.label(CarState.LISTENING))
        assertEquals("Di «Aurora»", CarScreen.label(CarState.WAITING))
        assertEquals(OrbState.THINKING, CarScreen.orb(CarState.THINKING))
        assertEquals(OrbState.IDLE, CarScreen.orb(CarState.WAITING))
    }
}
