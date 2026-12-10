package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactMatchTest {
    private val names = listOf("Mamá", "Rosa López", "Rosa Pérez", "Juan Carlos Ruiz", "Dr. Martínez")

    @Test fun ignoresAccentsAndCase() {
        assertEquals(ContactMatch.Result.One("Mamá"), ContactMatch.pick("mama", names))
        assertEquals(ContactMatch.Result.One("Dr. Martínez"), ContactMatch.pick("martinez", names))
    }

    @Test fun ambiguousNameListsTheCandidatesInsteadOfGuessing() {
        assertEquals(ContactMatch.Result.Many(listOf("Rosa López", "Rosa Pérez")), ContactMatch.pick("Rosa", names))
    }

    @Test fun exactNameWinsOverLongerOnes() {
        assertEquals(ContactMatch.Result.One("Rosa"), ContactMatch.pick("rosa", names + "Rosa"))
    }

    @Test fun fullerQueryNarrowsDown() {
        assertEquals(ContactMatch.Result.One("Rosa Pérez"), ContactMatch.pick("rosa perez", names))
    }

    @Test fun unknownOrEmptyIsNone() {
        assertEquals(ContactMatch.Result.None, ContactMatch.pick("Pedro", names))
        assertEquals(ContactMatch.Result.None, ContactMatch.pick("  ", names))
    }

    @Test fun recognisesPhoneNumbers() {
        assertTrue(ContactMatch.isNumber("+52 55 1234 5678"))
        assertFalse(ContactMatch.isNumber("Rosa 2"))
    }

    @Test fun aNameInsideAnotherWordIsNotAMatch() {
        assertEquals(ContactMatch.Result.None, ContactMatch.pick("Ana", listOf("Mariana", "Susana Díaz")))
        assertEquals(ContactMatch.Result.One("Ana Sofía"), ContactMatch.pick("ana", listOf("Mariana", "Ana Sofía")))
    }

    @Test fun startOfAWordStillWorks() {
        assertEquals(ContactMatch.Result.One("Rosa Pérez"), ContactMatch.pick("rosa p", names))
    }
}
