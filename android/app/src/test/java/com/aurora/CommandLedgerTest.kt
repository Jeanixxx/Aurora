package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class CommandLedgerTest {
    @Test fun unaOrdenReenviadaSeHaceUnaSolaVez() {
        val l = CommandLedger()
        assertEquals(setOf("a", "b"), l.receive(listOf("a", "b")))
        assertEquals("a,b", l.ack)
        assertEquals(emptySet<String>(), l.receive(listOf("a")))   // el hub la reenvió: ya se hizo
        assertEquals("a", l.ack)                                   // pero se vuelve a confirmar
    }

    @Test fun unaVueltaVaciaNoConfirmaNada() {
        val l = CommandLedger()
        l.receive(listOf("a"))
        l.receive(emptyList())
        assertEquals("", l.ack)
    }

    @Test fun recuerdaSoloLasUltimas() {
        val l = CommandLedger(keep = 2)
        l.receive(listOf("a", "b", "c"))
        assertEquals(setOf("a"), l.receive(listOf("a")))   // «a» ya se olvidó: con 200 esto no pasa en la práctica
    }
}
