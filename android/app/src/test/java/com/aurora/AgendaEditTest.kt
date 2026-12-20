package com.aurora

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgendaEditTest {
    private val now = "2026-12-19T12:15:00"
    private val today = "2026-12-19"
    private val base = AgendaState(listOf(
        Item(7, Item.Kind.REMINDER, "proveedor", "2026-12-18", "20:00", late = true, updatedAt = "2026-12-18T08:00:00"),
        Item(5, Item.Kind.REMINDER, "gym", today, "18:00", repeat = "daily"),
        Item(5, Item.Kind.REMINDER, "gym", "2026-12-20", "18:00", repeat = "daily", occurrence = 1),
        Item(4, Item.Kind.TASK, "tarjeta", today, "15:30", dur = 90, top = true),
        Item(6, Item.Kind.TASK, "cinta", today),
    ), listOf(Note(1, "sensor", "2026-12-19T09:12:00")), loaded = true)

    @Test fun rescheduleMovesAndClearsOverdue() {
        val s = AgendaEdit.apply(base, Change("reschedule", "reminder", 7, mapOf("day" to "2026-12-20", "time" to "20:00")), now)
        val r = s.find(Item.Kind.REMINDER, 7)!!
        assertEquals("2026-12-20", r.day); assertTrue(!r.late)
        // las repeticiones viejas de uno que se repite se van hasta que el hub mande las nuevas
        val g = AgendaEdit.apply(base, Change("reschedule", "reminder", 5, mapOf("day" to today, "time" to "19:00")), now)
        assertEquals(1, g.items.count { it.isReminder && it.id == 5 })
    }

    @Test fun taskWithoutDateLosesItsTime() {
        val s = AgendaEdit.apply(base, Change("schedule", "task", 4, mapOf("day" to null)), now)
        val t = s.find(Item.Kind.TASK, 4)!!
        assertNull(t.day); assertNull(t.time)
    }

    @Test fun statusAndUndo() {
        val c = Change("status", "task", 6, mapOf("status" to "done"))
        val s = AgendaEdit.apply(base, c, now)
        assertEquals(Item.Status.DONE, s.find(Item.Kind.TASK, 6)!!.status)
        assertEquals(listOf(Change("status", "task", 6, mapOf("status" to "todo"))), AgendaEdit.inverse(base, c))
        assertEquals(listOf(Change("reopen", "reminder", 7)), AgendaEdit.inverse(base, Change("complete", "reminder", 7)))
    }

    @Test fun notesOffline() {
        val add = AgendaEdit.apply(base, Change("add", "note", -3, mapOf("text" to "idea")), now)
        assertEquals(-3, add.notes.first().id)
        val conv = AgendaEdit.apply(base, Change("to_task", "note", 1, mapOf("tmp" to -9)), now)
        assertTrue(conv.notes.isEmpty()); assertEquals("sensor", conv.find(Item.Kind.TASK, -9)!!.title)
    }

    @Test fun rulesBeforeSending() {
        assertEquals("Un recordatorio necesita hora para sonar.",
                     AgendaEdit.problem(base, Change("reschedule", "reminder", 7, mapOf("day" to today, "time" to null)), today))
        val busy = base.copy(items = base.items + (10..12).map { Item(it, Item.Kind.TASK, "x", status = Item.Status.DOING) })
        assertTrue(AgendaEdit.problem(busy, Change("status", "task", 6, mapOf("status" to "doing")), today)!!.contains("3 en curso"))
        assertNull(AgendaEdit.problem(busy, Change("status", "task", 6, mapOf("status" to "done")), today))
    }

    @Test fun earlyHoursAskUnlessAlreadyThere() {
        assertEquals("03:00", AgendaEdit.needsEarlyConfirm(base, Change("reschedule", "reminder", 7, mapOf("day" to today, "time" to "03:00"))))
        assertNull(AgendaEdit.needsEarlyConfirm(base, Change("reschedule", "reminder", 7, mapOf("day" to today, "time" to "03:00", "confirm_early" to true))))
        assertNull(AgendaEdit.needsEarlyConfirm(base, Change("reschedule", "reminder", 7, mapOf("day" to today, "time" to "20:00"))))
        val early = base.copy(items = listOf(Item(1, Item.Kind.REMINDER, "x", today, "04:30")))
        assertNull(AgendaEdit.needsEarlyConfirm(early, Change("reschedule", "reminder", 1, mapOf("day" to "2026-12-20", "time" to "04:30"))))
    }

    @Test fun routesMatchTheHub() {
        val (method, path, body) = AgendaEdit.request(Change("reschedule", "reminder", 7, mapOf("day" to "2026-12-20", "time" to "09:00")))
        assertEquals("POST" to "/reminders/7/reschedule", method to path)
        assertEquals("2026-12-20" to "09:00", JSONObject(body!!).let { it.getString("day") to it.getString("time") })
        assertEquals("DELETE", AgendaEdit.request(Change("delete", "note", 3)).first)
        val sched = AgendaEdit.request(Change("schedule", "task", 4, mapOf("day" to null)))
        assertTrue(JSONObject(sched.third!!).isNull("day"))
        assertEquals("/notes/1/to-task", AgendaEdit.request(Change("to_task", "note", 1)).second)
    }

    @Test fun localAlarmsFollowTheAgenda() {
        val a = AgendaEdit.alarms(base, now, "2026-12-26")
        assertEquals(listOf(5, 5, AgendaEdit.TASK_ALARM + 4), a.map { it.id })
        assertTrue(a.none { it.id == 7 })   // vencido: ya no suena
    }

    @Test fun queueSurvivesAndBatches() {
        val q = SyncQueue()
        q.add(SyncQueue.Entry(1, now, Change("add", "task", -1, mapOf("text" to "cinta", "day" to null)), null))
        q.add(SyncQueue.Entry(2, now, Change("status", "task", -1, mapOf("status" to "doing")), "2026-12-18T08:00:00"))
        val again = SyncQueue.read(q.write())
        assertEquals(q.entries, again.entries)
        val batch = JSONObject(again.batch("tel"))
        assertEquals("tel", batch.getString("device"))
        assertEquals(-1, batch.getJSONArray("ops").getJSONObject(1).getInt("id"))
        assertEquals(setOf(1L, 2L), SyncQueue.answered("""{"results":[{"seq":1,"ok":true},{"seq":2,"ok":false}]}"""))
        again.drop(setOf(1L))
        assertEquals(1, again.size)
    }

    @Test fun aLongQueueGoesInParts() {
        val q = SyncQueue()
        for (i in 1..450) q.add(SyncQueue.Entry(i.toLong(), now, Change("add", "note", -i, mapOf("text" to "n$i")), null))
        val part = q.next()
        assertEquals(SyncQueue.PER_BATCH, part.size)
        assertEquals(SyncQueue.PER_BATCH, JSONObject(q.batch("tel", part)).getJSONArray("ops").length())
        q.drop(part.map { it.seq }.toSet())
        assertEquals(250, q.size)
        assertEquals(201L, q.next().first().seq)   // en orden
    }
}
