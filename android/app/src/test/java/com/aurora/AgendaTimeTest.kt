package com.aurora

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class AgendaTimeTest {
    private val mexico = ZoneId.of("America/Mexico_City")

    @Test fun timedEventsAreShownInLocalTime() {
        assertEquals("2026-12-11T10:00", AgendaEvent.localIso(1_797_004_800_000L, allDay = false, zone = mexico))
    }

    // Android guarda «todo el día» como medianoche UTC: pasarlo a hora local lo movería al día anterior
    @Test fun allDayEventsKeepTheirDate() {
        assertEquals("2026-12-12T00:00", AgendaEvent.localIso(1_797_033_600_000L, allDay = true, zone = mexico))
    }
}
