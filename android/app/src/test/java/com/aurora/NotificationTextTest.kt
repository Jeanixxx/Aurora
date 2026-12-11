package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationTextTest {
    @Test fun allMessagesOfAChatNotOnlyTheLast() {
        val t = NotificationText.build("Mamá", listOf("Mamá" to "¿Ya comiste?", "Mamá" to "Llámame"), emptyList(), "Llámame")
        assertEquals("¿Ya comiste?\nLlámame", t)
    }

    @Test fun groupMessagesSayWhoWroteThem() {
        val t = NotificationText.build("Familia", listOf("Rosa" to "Llego a las 8", "Juan" to "Yo a las 9"), emptyList(), null)
        assertEquals("Rosa: Llego a las 8\nJuan: Yo a las 9", t)
    }

    @Test fun inboxLinesThenPlainText() {
        assertEquals("Factura\nPromoción", NotificationText.build("Gmail", emptyList(), listOf("Factura", "Promoción"), "2 correos"))
        assertEquals("hola", NotificationText.build("X", emptyList(), emptyList(), "hola"))
        assertNull(NotificationText.build("X", emptyList(), emptyList(), "  "))
    }

    @Test fun tooLongKeepsTheNewest() {
        val many = (1..500).map { "Ana" to "mensaje número $it" }
        val t = NotificationText.build("Ana", many, emptyList(), null)!!
        assertTrue(t.length <= NotificationText.MAX && t.endsWith("mensaje número 500"))
    }
}
