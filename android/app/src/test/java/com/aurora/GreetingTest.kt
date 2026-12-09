package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class GreetingTest {
    @Test fun greetsByTimeOfDay() {
        assertEquals("Buenos días", Greeting.forHour(5))
        assertEquals("Buenos días", Greeting.forHour(11))
        assertEquals("Buenas tardes", Greeting.forHour(12))
        assertEquals("Buenas tardes", Greeting.forHour(18))
        assertEquals("Buenas noches", Greeting.forHour(19))
        assertEquals("Buenas noches", Greeting.forHour(2))
    }
}
