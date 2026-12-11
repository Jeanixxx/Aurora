package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class HubUrlNormalizeTest {
    @Test fun typedAddressIsCompletedAndCleaned() {
        assertEquals("http://desktop-x:8765", HubUrlPolicy.normalize("  desktop-x:8765/ "))
        assertEquals("http://desktop-x:8765", HubUrlPolicy.normalize("http://desktop-x:8765//"))
        assertEquals("https://hub.ejemplo.mx", HubUrlPolicy.normalize("https://hub.ejemplo.mx"))
        assertEquals("", HubUrlPolicy.normalize("   "))
    }
}
