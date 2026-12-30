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

    @Test fun losNombresPropiosQueConfundeVanSiempreYPrimero() {
        val l = Vocabulary.pick(Vocabulary.FIXED, List(300) { "Contacto$it" }, List(300) { "App $it" }, 200)
        for (n in listOf("Duet", "Ábaco", "Eureka", "Filament", "JeanLauncher")) assertEquals(true, l.indexOf(n) in 0 until Vocabulary.FIXED.size)
    }
}
