package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgendaTest {
    private val today = "2026-12-19"
    private val now = "2026-12-19T12:15"

    private fun r(id: Int, day: String?, time: String?, done: Boolean = false, dur: Int = 0) =
        Item(id, Item.Kind.REMINDER, "r$id", day, time, dur, done = done)
    private fun t(id: Int, day: String? = null, status: Item.Status = Item.Status.TODO, top: Boolean = false, time: String? = null, doneAt: String? = null) =
        Item(id, Item.Kind.TASK, "t$id", day, time, status = status, top = top, doneAt = doneAt)

    @Test fun overdueIsDerivedOnlyForRemindersNotDone() {
        assertTrue(Agenda.isOver(r(1, "2026-12-18", "20:00"), now))
        assertFalse(Agenda.isOver(r(1, "2026-12-18", "20:00", done = true), now))
        assertFalse(Agenda.isOver(r(1, today, "13:00"), now))
        assertFalse(Agenda.isOver(t(1, "2026-12-18"), now))
        assertTrue(Agenda.isOver(r(2, today, "13:00").copy(late = true), now))   // el hub ya lo marcó vencido
        assertEquals(Tone.OVERDUE, Agenda.lookOf(r(1, "2026-12-18", "20:00"), now))
        assertEquals(Tone.TASK, Agenda.lookOf(t(1), now))
    }

    @Test fun reminderDetectionByText() {
        listOf("llamar a las 5", "en 10 min revisar", "junta 18:30", "pagar 5 pm", "salir a la 1").forEach { assertTrue(it, Agenda.looksTimed(it)) }
        listOf("comprar cinta", "revisar 5 reportes", "llamar al proveedor").forEach { assertFalse(it, Agenda.looksTimed(it)) }
    }

    @Test fun dayRangeFitsOneScreenAndIncludesNow() {
        assertEquals(480 to 1020, Agenda.dayRange(listOf(r(1, today, "09:00"), r(2, today, "13:00", dur = 60)), isToday = false, nowMin = 0))
        // hoy a las 20:30 con un evento a las 8: llega hasta las 22
        val (s, e) = Agenda.dayRange(listOf(r(1, today, "08:00")), isToday = true, nowMin = 20 * 60 + 30)
        assertEquals(7 * 60, s); assertEquals(22 * 60, e)
        // vacío: 8 a 18 se amplía a 9 horas como mínimo
        val empty = Agenda.dayRange(emptyList(), false, 0)
        assertTrue(empty.second - empty.first >= 540)
        // tarde en la noche no se sale de las 24 h
        val late = Agenda.dayRange(listOf(r(1, today, "23:30")), false, 0)
        assertEquals(1440, late.second); assertEquals(540, late.second - late.first)
    }

    @Test fun overlappingEventsShareLanes() {
        val placed = Agenda.layout(listOf(r(1, today, "09:00", dur = 60), r(2, today, "09:30"), r(3, today, "11:00")))
        val byId = placed.associateBy { it.item.id }
        assertEquals(2, byId[1]!!.lanes); assertEquals(2, byId[2]!!.lanes)
        assertEquals(0, byId[1]!!.lane); assertEquals(1, byId[2]!!.lane)
        assertEquals(1, byId[3]!!.lanes)
    }

    @Test fun snapToQuarterHours() {
        assertEquals(600, Agenda.snap(0.5f, 480, 720))
        assertEquals(480, Agenda.snap(-1f, 480, 720))
        assertEquals(690, Agenda.snap(1f, 480, 720))   // cabe la media hora mínima
    }

    @Test fun limitsOfThree() {
        val items = listOf(t(1, status = Item.Status.DOING), t(2, status = Item.Status.DOING), t(3, status = Item.Status.DOING), t(4))
        assertTrue(Agenda.canStart(items, items[3])!!.contains("3 en curso"))
        assertNull(Agenda.canStart(items, items[0]))
        val tops = listOf(t(1, top = true), t(2, top = true), t(3, top = true), t(4),
                          t(5, top = true, status = Item.Status.DONE, doneAt = "2026-12-17T10:00:00"))
        assertEquals(3, Agenda.topList(tops, today).size)   // una prioridad hecha otro día ya no cuenta
        assertEquals("Ya tienes 3. Quita una para elegir otra.", Agenda.canTop(tops, tops[3], today))
    }

    @Test fun remindersGroupedByWhen() {
        val items = listOf(r(7, "2026-12-18", "20:00"), r(3, today, "13:00"), r(1, today, "08:00", done = true), r(25, "2026-12-20", "11:00"),
                           r(10, "2026-12-22", "14:00"), r(24, "2027-01-01", "09:00"), r(99, "2026-12-23", "10:00").copy(occurrence = 1))
        val v = Agenda.reminderView(items, today, now)
        assertEquals(listOf(7), v.over.map { it.id })
        assertEquals(listOf(1, 3), v.today.map { it.id })
        assertEquals(listOf(25), v.tomorrow.map { it.id })
        assertEquals(listOf(10), v.week.map { it.id })
        assertEquals(listOf(24), v.later.map { it.id })
        assertEquals(3, v.next?.id)
        assertEquals(5, v.open)   // 4 próximos sin hacer + 1 vencido; las repeticiones no cuentan
    }

    @Test fun tasksSplitLikeThePrototype() {
        val items = listOf(t(2, today, Item.Status.DONE, top = true, doneAt = "$today T10:00".replace(" ", "")), t(4, today, top = true),
                           t(6, today), t(9, "2026-12-22"), t(30, "2026-12-17"), t(17), t(18, status = Item.Status.DOING))
        val v = Agenda.taskView(items, today)
        assertEquals(listOf(2, 4), v.tops.map { it.id })
        assertEquals(listOf(30), v.late.map { it.id })
        assertEquals(listOf(6), v.today.map { it.id })
        assertEquals(listOf(9), v.next.map { it.id })
        assertEquals(listOf(17, 18), v.noDate.map { it.id })
        assertEquals(3, v.todayTotal); assertEquals(1, v.todayDone)
        assertEquals(6, v.counts[Agenda.Filter.ALL]); assertEquals(2, v.counts[Agenda.Filter.NONE])
    }

    @Test fun datesInSpanish() {
        assertEquals("Sábado 19 de diciembre", Agenda.longDate(today))
        assertEquals("lun 21 dic", Agenda.shortDate("2026-12-21"))
        assertEquals("Mañana", Agenda.dayLabel("2026-12-20", today))
        assertEquals("2026-12-14", Agenda.mondayOf(today))
        assertEquals("14 dic – 20 dic", Agenda.weekTitle(today))
        assertEquals("2027-02-28", Agenda.addMonths("2027-01-31", 1))
        assertEquals("45 min", Agenda.countdown(r(1, today, "13:00"), today, 12 * 60 + 15))
        assertEquals("1 día", Agenda.countdown(r(1, "2026-12-20", "13:00"), today, 12 * 60 + 15))
        assertEquals("13:00 – 13:30", Agenda.range(r(1, today, "13:00")))
    }

    @Test fun parsesNewAndOldHub() {
        val board = """{"today":"$today","version":2,
          "overdue":[{"id":7,"due":"2026-12-18T20:00:00","text":"proveedor","dur":null,"note":"","repeat":null}],
          "reminders":[{"id":5,"due":"2026-12-19T18:00:00","text":"gym","repeat":"daily"},{"id":5,"due":"2026-12-20T18:00:00","text":"gym","repeat":"daily"},
                       {"id":3,"due":"2026-12-19T13:00:00","text":"comida","dur":60},{"broken":true}],
          "done_reminders":[{"id":1,"due":"2026-12-19T08:00:00","text":"junta","done":true}],
          "tasks":{"todo":[{"id":4,"text":"tarjeta","day":"2026-12-19","time":"15:30","dur":90,"top":true,"status":"todo"},{"id":17,"text":"cuarto","day":null}],
                   "doing":[{"id":18,"text":"lista","day":null}],"done":[{"id":2,"text":"reporte","day":"2026-12-19","done_at":"2026-12-19T10:30:00"}]}}"""
        val s = Agenda.parse(board, """{"items":["x"],"notes":[{"id":3,"text":"idea","created_at":"2026-12-18T21:40:00","pin":true}]}""")
        assertTrue(s.find(Item.Kind.REMINDER, 7)!!.late)
        assertEquals(listOf(0, 1), s.items.filter { it.isReminder && it.id == 5 }.map { it.occurrence })
        assertEquals(60, s.find(Item.Kind.REMINDER, 3)!!.dur)
        assertTrue(s.find(Item.Kind.REMINDER, 1)!!.done)
        val tarjeta = s.find(Item.Kind.TASK, 4)!!
        assertEquals("15:30", tarjeta.time); assertTrue(tarjeta.top); assertEquals(90, tarjeta.dur)
        assertEquals(Item.Status.DOING, s.find(Item.Kind.TASK, 18)!!.status)
        assertEquals(Item.Status.DONE, s.find(Item.Kind.TASK, 2)!!.status)
        assertEquals(listOf(Note(3, "idea", "2026-12-18T21:40:00", true)), s.notes)
        // hub viejo: notas solo texto, pendientes sin hora
        val old = Agenda.parse("""{"tasks":{"todo":[{"id":1,"text":"a","day":"2026-12-19"}]}}""", """{"items":["11/12/2026: x","12/12/2026: y"]}""")
        assertNull(old.find(Item.Kind.TASK, 1)!!.time)
        assertEquals(listOf("12/12/2026: y", "11/12/2026: x"), old.notes.map { it.text })
        assertTrue(old.notes.all { it.id < 0 })
        assertFalse(Agenda.parse("no es json", null).loaded)
    }

    @Test fun cacheRoundTrip() {
        val s = AgendaState(listOf(r(1, today, "09:00", dur = 45).copy(repeat = "daily", note = "x", updatedAt = "2026-12-19T09:00:00"),
                                   t(2, null, Item.Status.DOING, top = true)), listOf(Note(1, "n", "2026-12-19T09:00:00", true)), loaded = true)
        assertEquals(s, Agenda.read(Agenda.write(s)))
        assertNull(Agenda.read("{}"))
    }

    @Test fun notesSearchAndPinned() {
        val (pinned, rest) = Agenda.notesView(listOf(Note(1, "Probar sensor", "2026-12-19", true), Note(2, "Regalo", "2026-12-16"),
                                                     Note(3, "sensor nuevo", "2026-12-18")), "SENSOR")
        assertEquals(listOf(1), pinned.map { it.id }); assertEquals(listOf(3), rest.map { it.id })
    }
}
