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

    /** 0.35.2: con el teléfono apagado a la hora, nadie avisaba: el hub creía que ya había sonado aquí. */
    @Test fun loQueNoSonoSeAvisaUnaVezYSoloSiEsReciente() {
        val antier = AlarmPlan.Item(1, "2026-12-29T08:00:00", "viejo")
        val perdida = AlarmPlan.Item(2, "2026-12-31T04:00:00", "placas")
        val sono = AlarmPlan.Item(3, "2026-12-31T05:00:00", "agua")
        val sigue = AlarmPlan.Item(4, "2026-12-31T09:00:00", "junta")
        val fue = { rang: Set<String> -> AlarmPlan.perdidas(listOf(sigue, perdida, antier, sono, perdida), rang, "2026-12-30T07:00:00", "2026-12-31T07:00:00") }
        assertEquals(listOf(perdida), fue(setOf(sono.key)))
        assertEquals(emptyList<AlarmPlan.Item>(), fue(setOf(sono.key, perdida.key)))
    }
}
