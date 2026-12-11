package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class VocabularyTest {
    @Test fun mixesContactsAndAppsWithoutRepeatingOrStarvingEither() {
        assertEquals(
            listOf("Aurora", "Rosa", "Spotify", "Osvaldo", "Instagram"),
            Vocabulary.pick(listOf("Aurora"), listOf("Rosa", "Osvaldo", "Pedro"), listOf("Spotify", "Instagram", "aurora"), limit = 5),
        )
    }

    @Test fun skipsNumbersAndVeryLongNames() {
        assertEquals(listOf("Ana"), Vocabulary.pick(emptyList(), listOf("+52 55 1234", "x".repeat(60), " Ana "), emptyList(), limit = 10))
    }
}
