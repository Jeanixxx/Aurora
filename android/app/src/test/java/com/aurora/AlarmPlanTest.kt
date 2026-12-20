package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmPlanTest {
    private val now = "2026-12-11T09:00:00"
    private fun a(id: Int, due: String, text: String = "x") = AlarmPlan.Item(id, due, text)

    @Test fun onlyFutureAlarmsAreSet() {
        assertEquals(listOf(a(2, "2026-12-11T10:00:00")), AlarmPlan.toSet(listOf(a(1, "2026-12-11T08:00:00"), a(2, "2026-12-11T10:00:00")), now))
    }

    @Test fun deletedOrMovedAlarmsAreCancelledButRingingOnesAreLeftAlone() {
        val old = listOf(a(1, "2026-12-11T09:00:00"), a(2, "2026-12-11T10:00:00"), a(3, "2026-12-11T11:00:00"))
        val new = listOf(a(3, "2026-12-11T11:00:00", "otro texto"), a(2, "2026-12-12T10:00:00"))
        assertEquals(listOf(old[1]), AlarmPlan.toCancel(old, new, now))
    }

    @Test fun theSoonNoticeComesTenMinutesBefore() {
        assertEquals("2026-12-11T09:50:00", AlarmPlan.soonAt(a(1, "2026-12-11T10:00:00"), now))
    }

    @Test fun noSoonNoticeWhenThatMomentAlreadyPassedOrTheDateIsBad() {
        assertEquals(null, AlarmPlan.soonAt(a(1, "2026-12-11T09:05:00"), now))
        assertEquals(null, AlarmPlan.soonAt(a(1, "2026-12-11T09:10:00"), now))
        assertEquals(null, AlarmPlan.soonAt(a(1, "mañana"), now))
    }
}
