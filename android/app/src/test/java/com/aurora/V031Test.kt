package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.31 (fase 4 del plan): los ajustes del teléfono que Aurora puede cambiar con Shizuku, y nada más. */
class V031Test {
    @Test fun cadaAjusteTieneSuComando() {
        assertEquals(listOf(listOf("cmd", "wifi", "set-wifi-enabled", "enabled")), AjustesTelefono.comandos("wifi", "on"))
        assertEquals(listOf(listOf("cmd", "connectivity", "airplane-mode", "disable")), AjustesTelefono.comandos("avion", "off"))
        assertEquals(listOf(listOf("cmd", "notification", "set_dnd", "priority")), AjustesTelefono.comandos("no_molestar", "on"))
        for (a in AjustesTelefono.NOMBRES) assertTrue(a, AjustesTelefono.comandos(a, if (a == "brillo") "50" else "on") != null)
    }

    @Test fun elBrilloVaDe0a100() {
        val c = AjustesTelefono.comandos("brillo", "100")!!
        assertEquals(listOf("settings", "put", "system", "screen_brightness", "255"), c.last())
        assertEquals("0", AjustesTelefono.comandos("brillo", "0")!!.last().last())
        assertNull(AjustesTelefono.comandos("brillo", "101"))
        assertNull(AjustesTelefono.comandos("brillo", "mucho"))
    }

    @Test fun loQueNoEstaEnLaListaNoCorre() {
        assertNull(AjustesTelefono.comandos("root", "on"))
        assertNull(AjustesTelefono.comandos("wifi", "quizá"))
        assertNull(AjustesTelefono.comandos("wifi; reboot", "on"))
    }

    @Test fun elPanelDiceQueFalta() {
        assertEquals(TimbreElige.Tono.ON, AjustesTelefono.texto(AjustesTelefono.Estado.LISTO).first)
        for (e in AjustesTelefono.Estado.values().filter { it != AjustesTelefono.Estado.LISTO })
            assertEquals(TimbreElige.Tono.WARN, AjustesTelefono.texto(e).first)
    }
}
