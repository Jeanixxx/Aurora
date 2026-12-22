package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.30 (fase 3 del plan): el timbre de ntfy en el teléfono. */
class V030Test {
    @Test fun prefiereNtfy() {
        assertEquals(TimbreElige.NTFY, TimbreElige.elegir(listOf("org.otro.push", TimbreElige.NTFY), "com.aurora"))
    }

    @Test fun sinNtfyUsaOtroPeroNuncaAurora() {
        assertEquals("org.otro.push", TimbreElige.elegir(listOf("com.aurora", "org.otro.push"), "com.aurora"))
        assertNull(TimbreElige.elegir(listOf("com.aurora"), "com.aurora"))
        assertNull(TimbreElige.elegir(emptyList(), "com.aurora"))
    }

    @Test fun elPanelDiceQueFalta() {
        assertEquals(TimbreElige.Tono.WARN, TimbreElige.estado(null, "", false).first)
        assertTrue(TimbreElige.estado(null, "", false).second.contains("ntfy"))
        assertEquals(TimbreElige.Tono.WARN, TimbreElige.estado(TimbreElige.NTFY, "", false).first)
        assertEquals(TimbreElige.Tono.WARN, TimbreElige.estado(TimbreElige.NTFY, "https://ntfy.sh/upX?up=1", false).first)
        assertTrue(TimbreElige.estado(TimbreElige.NTFY, "", false, fallo = "NETWORK").second.contains("NETWORK"))
        assertEquals(TimbreElige.Tono.ON, TimbreElige.estado(TimbreElige.NTFY, "https://ntfy.sh/upX?up=1", true).first)
    }
}
