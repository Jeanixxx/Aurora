package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class PageDataTest {
    @Test fun remindersShowDayAndTime() {
        val body = """{"items":[{"id":3,"due":"2026-12-14T09:30:00","text":"Llamar a Juan"}]}"""
        assertEquals(listOf(PageItem("r3", "Llamar a Juan", "14/12 09:30")), PageData.reminders(body))
    }

    @Test fun tasksAndNotesNewestFirst() {
        assertEquals(listOf("pedir refacciones"), PageData.tasks("""{"items":[{"id":1,"text":"pedir refacciones"}]}""").map { it.text })
        assertEquals(listOf("segunda", "primera"), PageData.notes("""{"items":["primera","segunda"]}""").map { it.text })
    }

    @Test fun learnedCarriesItsForgetPath() {
        val body = """{"facts":[{"id":2,"text":"Vive en Puebla"}],"habits":[{"id":5,"label":"«amorcito» → Rosa"}]}"""
        assertEquals(listOf("/learned/facts/2", "/learned/habits/5"), PageData.learned(body).map { it.forget })
    }

    @Test fun olvidarTodoDiceLoQueContestaElHub() {
        assertEquals("Olvidé todo. En la PC quedan 3 copias.", PageData.dicho("""{"deleted":2,"say":" Olvidé todo. En la PC quedan 3 copias. ","backups":3}"""))
        assertEquals(null, PageData.dicho("""{"deleted":2}"""))   // sin copias, o un hub anterior
        assertEquals(null, PageData.dicho("no es json"))
    }

    @Test fun oddShapesAreSkippedNotFatal() {
        assertEquals(emptyList<PageItem>(), PageData.tasks("no es json"))
        assertEquals(emptyList<PageItem>(), PageData.reminders("""{"items":[{"id":1},"x",7]}"""))
        assertEquals("sin fecha", PageData.when_("sin fecha"))
    }

    @Test fun aNewNoteDoesNotRenameTheOldOnes() {
        val before = PageData.notes("""{"items":["a","b","b"]}""").map { it.key }
        val after = PageData.notes("""{"items":["a","b","b","c"]}""").map { it.key }
        assertEquals(1, (after - before.toSet()).size)
        assertEquals(emptyList<String>(), before - after.toSet())
    }
}
