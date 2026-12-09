package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoicePickTest {
    private fun v(name: String, lang: String, q: Int = 400, net: Boolean = false) = VoiceInfo(name, lang, q, net)

    @Test fun emptyOrNonSpanishGivesNull() {
        assertNull(VoicePick.best(emptyList()))
        assertNull(VoicePick.best(listOf(v("en", "en-US"), v("fr", "fr-FR"))))
    }

    @Test fun prefersMexicoOverOtherRegions() {
        val best = VoicePick.best(listOf(v("es", "es-ES", 500), v("mx", "es-MX", 300), v("us", "es-US", 500)))
        assertEquals("mx", best?.name)
    }

    @Test fun regionOrderIsMxUsLatamSpain() {
        val r = VoicePick.ranked(listOf(v("es", "es-ES"), v("lat", "es-419"), v("us", "es-US"), v("mx", "es-MX"))).map { it.name }
        assertEquals(listOf("mx", "us", "lat", "es"), r)
    }

    @Test fun sameRegionHigherQualityWins() {
        assertEquals("hi", VoicePick.best(listOf(v("lo", "es-MX", 200), v("hi", "es-MX", 500)))?.name)
    }

    @Test fun tieOnQualityPrefersOfflineVoice() {
        assertEquals("local", VoicePick.best(listOf(v("net", "es-MX", 400, true), v("local", "es-MX", 400, false)))?.name)
    }

    @Test fun underscoreLocaleIsAccepted() {
        assertEquals("mx", VoicePick.best(listOf(v("mx", "es_MX")))?.name)
    }

    @Test fun voiceStatusDoesNotCryWolfWhileEngineWarmsUpOrWhenSpanishWorks() {
        assertEquals(VoiceStatus.Kind.LISTED, VoiceStatus.kind(true, 2, true))
        assertEquals(VoiceStatus.Kind.PREPARING, VoiceStatus.kind(false, 0, false))
        assertEquals(VoiceStatus.Kind.SYSTEM_SPANISH, VoiceStatus.kind(true, 0, true))
        assertEquals(VoiceStatus.Kind.MISSING, VoiceStatus.kind(true, 0, false))
    }
}
