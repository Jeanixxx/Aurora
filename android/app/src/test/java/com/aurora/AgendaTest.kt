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

    @Test fun limitsOfThree() {
        val items = listOf(t(1, status = Item.Status.DOING), t(2, status = Item.Status.DOING), t(3, status = Item.Status.DOING), t(4))
        assertTrue(Agenda.canStart(items, items[3])!!.contains("3 en curso"))
        assertNull(Agenda.canStart(items, items[0]))
        val tops = listOf(t(1, top = true), t(2, top = true), t(3, top = true), t(4),
                          t(5, top = true, status = Item.Status.DONE, doneAt = "2026-12-17T10:00:00"))
        assertEquals(3, Agenda.topList(tops, today).size)   // una prioridad hecha otro día ya no cuenta
        assertEquals("Ya tienes 3. Quita una para elegir otra.", Agenda.canTop(tops, tops[3], today))
    }

    @Test fun datesInSpanish() {
        assertEquals("lun 21 dic", Agenda.shortDate("2026-12-21"))
        assertEquals("Mañana", Agenda.dayLabel("2026-12-20", today))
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

}
