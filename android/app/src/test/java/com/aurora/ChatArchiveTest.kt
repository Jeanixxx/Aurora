package com.aurora

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatArchiveTest {
    private val mexico = ZoneId.of("America/Mexico_City")

    @Test fun everyMessageSurvivesTheRoundTripEvenWithNewlinesAndQuotes() {
        val e = ChatArchive.Entry(1_797_004_800_000L, false, "Línea 1\nLínea \"2\"\t¿ok?")
        assertEquals(e, ChatArchive.decode(ChatArchive.encode(e)))
        assertNull(ChatArchive.decode("basura"))
    }

    @Test fun theTranscriptNamesWhoSpoke() {
        val text = ChatArchive.format(listOf(ChatArchive.Entry(1_797_004_800_000L, true, "hola"), ChatArchive.Entry(1_797_004_860_000L, false, "Buenos días")), mexico)
        assertEquals("[11/12/2026 10:00] Tú: hola\n\n[11/12/2026 10:01] Aurora: Buenos días", text)
    }
}
