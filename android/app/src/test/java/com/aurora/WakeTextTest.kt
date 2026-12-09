package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeTextTest {
    @Test fun partialAndFinalWithAuroraTrigger() {
        assertTrue(WakeText.heardWake("""{ "partial" : "aurora" }"""))
        assertTrue(WakeText.heardWake("""{"text":"hola aurora"}"""))
        assertTrue(WakeText.heardWake("""{"text":"AURORA"}"""))
    }

    @Test fun otherWordsDoNotTrigger() {
        assertFalse(WakeText.heardWake("""{"partial":""}"""))
        assertFalse(WakeText.heardWake("""{"text":"[unk]"}"""))
        assertFalse(WakeText.heardWake("""{"text":"auroras boreales"}"""))
        assertFalse(WakeText.heardWake("not json"))
    }

    @Test fun zipStripsRootFolder() {
        assertEquals("am/final.mdl", SafeZip.relative("vosk-model-small-es-0.42/am/final.mdl"))
        assertEquals("README", SafeZip.relative("model/README"))
    }

    @Test fun zipRejectsRootAndEscapes() {
        assertNull(SafeZip.relative("vosk-model-small-es-0.42/"))
        assertNull(SafeZip.relative("model/../../evil.so"))
        assertNull(SafeZip.relative("model/./x"))
        assertNull(SafeZip.relative("../evil"))
    }
}
