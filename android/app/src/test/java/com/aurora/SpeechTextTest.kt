package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextTest {
    @Test fun stripsMarkdownLinksAndBullets() {
        val t = SpeechText.clean("## Hoy\n- **Reunión** a las 10\n- Ver [el plan](https://x.com/a) ya\nMás en https://y.com/z fin")
        assertFalse(t.contains("*") || t.contains("#") || t.contains("http") || t.contains("]("))
        assertTrue(t.contains("Reunión a las 10"))
        assertTrue(t.contains("Ver el plan ya"))
    }

    @Test fun removesEmojiButKeepsAccentsAndPunctuation() {
        assertEquals("¡Listo, señor! Mañana", SpeechText.clean("¡Listo, señor! 😀 Mañana"))
    }

    @Test fun collapsesSpacesAndTrims() {
        assertEquals("a b", SpeechText.clean("  a    b  "))
    }

    @Test fun chunksRespectLimitAndNeverEmpty() {
        val text = "Primera frase corta. Segunda frase un poco más larga que la primera. Tercera."
        val parts = SpeechText.chunks(text, 40)
        assertTrue(parts.all { it.isNotEmpty() && it.length <= 40 })
        assertEquals(text.replace(" ", ""), parts.joinToString("").replace(" ", ""))
    }

    @Test fun longSentenceIsCutAtWords() {
        val long = List(30) { "palabra" }.joinToString(" ")
        val parts = SpeechText.chunks(long, 50)
        assertTrue(parts.size > 1 && parts.all { it.length <= 50 && !it.startsWith(" ") })
        assertEquals(long, parts.joinToString(" "))
    }

    @Test fun emptyTextGivesNoChunks() {
        assertTrue(SpeechText.chunks("   ", 100).isEmpty())
    }
}
