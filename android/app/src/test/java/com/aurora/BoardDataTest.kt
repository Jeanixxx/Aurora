package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardDataTest {
    private val body = """
        {"today":"2026-12-18",
         "overdue":[{"id":1,"due":"2026-12-17T09:00:00","text":"placas"}],
         "reminders":[{"id":2,"due":"2026-12-18T16:30:00","text":"cita"},{"bad":true}],
         "tasks":{"todo":[{"id":3,"text":"pintar","day":"2026-12-18"},{"id":4,"text":"sin día","day":null}],
                  "doing":[{"id":5,"text":"reporte","day":null}],"done":[{"id":6,"text":"listo","day":null}]}}
    """.trimIndent()

    @Test fun parsesEveryColumn() {
        val b = BoardData.parse(body)
        assertEquals("2026-12-18", b.today)
        assertEquals(listOf(1), b.overdue.map { it.id })
        assertEquals(listOf(2), b.reminders.map { it.id })
        assertEquals("16:30", b.reminders[0].time)
        assertEquals(listOf(3, 4), b.todo.map { it.id })
        assertEquals("", b.todo[1].day)
        assertEquals(listOf(5), b.doing.map { it.id })
        assertEquals(listOf(6), b.done.map { it.id })
    }

    @Test fun groupsByDayWithOverdueFirst() {
        val days = BoardData.parse(body).byDay()
        assertEquals(listOf(1), days["2026-12-17"]?.map { it.id })
        assertEquals(listOf(2, 3), days["2026-12-18"]?.map { it.id }?.sorted())
        assertTrue(days.keys.none { it.isEmpty() })
    }

    @Test fun brokenBodyIsEmpty() {
        assertTrue(BoardData.parse("no es json").overdue.isEmpty())
        assertEquals("18/12", BoardData.short("2026-12-18"))
    }
}
