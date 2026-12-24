package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudifonosTest {
    private val bocina = 2; private val auricular = 1; private val cable = 3

    @Test fun prefiereElDeBajoConsumoYLuegoElDeLlamadas() {
        assertEquals(26, Audifonos.conMicrofono(listOf(bocina, 7, 8, 26)))
        assertEquals(7, Audifonos.conMicrofono(listOf(auricular, bocina, 8, 7)))
    }

    @Test fun sinMicrofonoBluetoothSeOyeConElTelefono() {
        assertNull(Audifonos.conMicrofono(listOf(auricular, bocina)))
        assertNull(Audifonos.conMicrofono(listOf(bocina, 8)))   // unas bocinas Bluetooth: suenan, pero no oyen
        assertNull(Audifonos.conMicrofono(listOf(cable)))       // con cable, Android ya usa su micrófono solo
        assertNull(Audifonos.conMicrofono(emptyList()))
    }

    @Test fun hayAudifonosAunqueSoloSuenen() {
        assertTrue(Audifonos.hay(listOf(bocina, 8)))
        assertTrue(Audifonos.hay(listOf(7)))
        assertFalse(Audifonos.hay(listOf(auricular, bocina)))
    }

    @Test fun esperaAQueVuelvaElSonidoDeLaMusica() {
        assertEquals(Audifonos.ASIENTA, Audifonos.falta(ahora = 1000, cerrado = 1000))
        assertEquals(Audifonos.ASIENTA - 200, Audifonos.falta(ahora = 1200, cerrado = 1000))
        assertEquals(0L, Audifonos.falta(ahora = 9000, cerrado = 1000))
        assertEquals(0L, Audifonos.falta(ahora = 9000, cerrado = 0))        // nunca se abrió: no se espera nada
        assertEquals(0L, Audifonos.falta(ahora = 100, cerrado = 5000))      // un reloj que retrocede no la deja callada
    }

    @Test fun sabeQuienAtiendeElBoton() {
        assertEquals(Audifonos.Dueno.AURORA, Audifonos.dueno("com.aurora", "com.aurora"))
        assertEquals(Audifonos.Dueno.ELIGE, Audifonos.dueno("android", "com.aurora"))
        assertEquals(Audifonos.Dueno.ELIGE, Audifonos.dueno("com.android.intentresolver", "com.aurora"))
        assertEquals(Audifonos.Dueno.OTRA, Audifonos.dueno("com.google.android.googlequicksearchbox", "com.aurora"))
        assertEquals(Audifonos.Dueno.NADIE, Audifonos.dueno(null, "com.aurora"))
    }

    @Test fun laFilaDiceQueFalta() {
        assertEquals("on" to "FreeBuds Pro 5: mantén presionado su botón", Audifonos.fila("FreeBuds Pro 5", Audifonos.Dueno.AURORA))
        assertEquals("wait", Audifonos.fila(null, Audifonos.Dueno.AURORA).first)          // listos, pero sin conectar
        for (d in listOf(Audifonos.Dueno.ELIGE, Audifonos.Dueno.OTRA, Audifonos.Dueno.NADIE)) assertEquals("warn", Audifonos.fila("FreeBuds", d).first)
        assertTrue(Audifonos.fila(null, Audifonos.Dueno.ELIGE).second.contains("Siempre"))
        assertTrue(Audifonos.fila(null, Audifonos.Dueno.OTRA).second.contains("otra app"))
    }
}
