package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class AppFilterTest {
    @Test fun uncheckedAppsAreMutedAndCheckedOnesAreReadAgain() {
        assertEquals(setOf("b", "z"), AppFilter.muted(setOf("a", "z"), listOf("a", "b"), setOf("a")))
    }

    @Test fun appsAreListedByName() {
        assertEquals(listOf("2" to "banco", "1" to "WhatsApp"), AppFilter.sorted(listOf("1" to "WhatsApp", "2" to "banco")))
    }
}
