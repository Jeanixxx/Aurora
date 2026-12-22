package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLinkReplyTest {
    @Test fun elCatalogoPasaTalCualAlHub() {
        val (ok, detail) = AppLinkReply.interpret("Filament Studio", "tools", """{"ok": true, "tools": [{"name": "pedidos_pendientes"}]}""")
        assertTrue(ok)
        assertTrue(detail.contains("pedidos_pendientes"))
    }

    @Test fun unaHerramientaDevuelveElMensajeDeLaApp() =
        assertEquals(true to "3 pedidos sin entregar", AppLinkReply.interpret("Filament Studio", "run", """{"ok": true, "message": "3 pedidos sin entregar"}"""))

    @Test fun elErrorDeLaAppSeDiceTalCual() =
        assertEquals(false to "No existe el pedido 12", AppLinkReply.interpret("Filament Studio", "run", """{"ok": false, "error": "No existe el pedido 12"}"""))

    @Test fun sinRespuestaOConBasuraNoFingeQueSeHizo() {
        assertFalse(AppLinkReply.interpret("Filament Studio", "run", null).first)
        assertFalse(AppLinkReply.interpret("Filament Studio", "run", "hola").first)
    }

    // 0.28: solo se le habla a la app si es la dueña del proveedor y tiene la firma de sus APK publicadas.
    private val h = "7AE31F9235ECBBE3DE479F29EE0EA166AD48F3C21E3802D114D541842C704BC5"

    @Test fun confiaSoloEnLaAppConSuFirma() {
        assertEquals(null, AppLinkReply.distrust("Filament Studio", "mx.taller.app", h, "mx.taller.app", listOf(h.lowercase())))
        assertTrue(AppLinkReply.distrust("Filament Studio", "mx.taller.app", h, null, emptyList())!!.contains("no está instalada"))
        assertTrue(AppLinkReply.distrust("Filament Studio", "mx.taller.app", h, "mx.otra", listOf(h))!!.contains("Otra app"))
        assertTrue(AppLinkReply.distrust("Filament Studio", "mx.taller.app", h, "mx.taller.app", listOf("00"))!!.contains("firma"))
        assertTrue(AppLinkReply.distrust("Filament Studio", "mx.taller.app", h, "mx.taller.app", listOf(h, h))!!.contains("firma"))
        assertTrue(AppLinkReply.distrust("Filament Studio", "mx.taller.app", "", "mx.taller.app", listOf(h))!!.contains("firma"))
    }
}
