package com.aurora

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.26: Hoy como carrusel de la misma agenda, pares repetidos, compras, notas que se mueven e historial. */
class V026Test {
    private val today = "2026-12-21"
    private val nowKey = "2026-12-21T10:30"
    private val state = AgendaState(listOf(
        Item(7, Item.Kind.REMINDER, "proveedor", "2026-12-20", "20:00", late = true),
        Item(1, Item.Kind.REMINDER, "junta de mantenimiento", today, "09:00", dur = 60),
        Item(2, Item.Kind.REMINDER, "llevar factura", today, "16:00"),
        Item(4, Item.Kind.TASK, "desparasitar gatos", today),
        Item(5, Item.Kind.TASK, "tarjeta", today, "12:00", status = Item.Status.DONE, doneAt = "2026-12-21T10:00:00"),
        Item(6, Item.Kind.TASK, "espuma para colchón", list = "compras"),
        Item(8, Item.Kind.TASK, "otro día", "2026-12-22", "09:00"),
    ), listOf(Note(1, "a"), Note(2, "b"), Note(3, "c")), loaded = true)

    // ---- Hoy: lo mismo que el Calendario de hoy, en el orden en que pasa

    @Test fun todayCardsAreTheCalendarOfToday() {
        val events = listOf(AgendaEvent("Dentista", "2026-12-21T13:00", false, "Centro", 45), AgendaEvent("Mañana", "2026-12-22T09:00", false, ""),
                            AgendaEvent("Navidad familia", "2026-12-21T00:00", true, ""))
        val cards = TodayCards.build(state, events, today, nowKey)
        assertEquals(listOf("proveedor", "junta de mantenimiento", "Dentista", "llevar factura", "desparasitar gatos", "Navidad familia", "tarjeta"),
                     cards.map { it.title })
        assertTrue(cards[0].late)
        assertEquals("10:00", cards[1].end)
        assertEquals("13:45", cards[2].end)
        assertEquals(TodayCard.Kind.EVENT, cards[2].kind); assertNull(cards[2].item)
        assertTrue(cards.last().done)
        assertFalse(cards.any { it.title == "otro día" || it.title == "espuma para colchón" })
    }

    @Test fun progressCountsDoneAndFinishedEvents() {
        val cards = TodayCards.build(state, listOf(AgendaEvent("Café", "2026-12-21T08:00", false, "", 30)), today, nowKey)
        assertEquals(2 to cards.size, TodayCards.progress(cards, nowKey))   // la tarjeta hecha y el café que ya terminó
    }

    @Test fun moneyLineFromAbaco() {
        val snap = """{"totals":{"available":3258.5},"accounts":[{"name":"Efectivo","balance":2160},{"name":"Débito","balance":1098.15}]}"""
        assertEquals("Disponible $3,258.50" to "Efectivo $2,160.00 · Débito $1,098.15", TodayCards.money(snap))
        assertNull(TodayCards.money("{}")); assertNull(TodayCards.money("no es json"))
        assertEquals("-$12.00", TodayCards.cash(-12.0))
    }

    @Test fun eventsBecomeReadOnlyItems() {
        val items = AgendaEvent.items(listOf(AgendaEvent("A", "2026-12-21T09:00", false, "", 30), AgendaEvent("B", "2026-12-21T00:00", true, "")))
        assertEquals(listOf("e-1", "e-2"), items.map { it.key })
        assertTrue(items.all { it.isEvent && !it.isReminder && !it.isTask })
        assertNull(items[1].time)
        assertEquals(Tone.EVENT, Agenda.lookOf(items[0], nowKey))
    }

    // ---- pares repetidos

    @Test fun duplicatePairsParseAndResolve() {
        val body = """{"pairs":[{"key":"reminder:2|task:9","a":{"kind":"reminder","id":2,"text":"llevar factura"},
            "b":{"kind":"task","id":9,"text":"Llevarle la factura a la tía"},"a_said":"el recordatorio «llevar factura» (lunes)","b_said":""},
            {"key":"x","a":{"kind":"nota","id":1}}]}"""
        val pairs = Duplicates.parse(body)
        assertEquals(1, pairs.size)
        assertEquals("el recordatorio «llevar factura» (lunes)", pairs[0].a.said)
        assertEquals("Llevarle la factura a la tía", pairs[0].b.said)   // sin «said», el texto
        assertEquals(JSONObject("""{"key":"reminder:2|task:9","keep":{"kind":"task","id":9}}""").toString(),
                     JSONObject(Duplicates.resolve(pairs[0], pairs[0].b)).toString())
        assertTrue(JSONObject(Duplicates.resolve(pairs[0], null)).getBoolean("distinct"))
        assertEquals(emptyList<DupPair>(), Duplicates.parse("""{"detail":"Not Found"}"""))
        assertEquals(emptyList<DupPair>(), Duplicates.parse(null))
    }

    @Test fun similarMatchesTheHubRule() {
        assertTrue(Similar.same("Llevar factura a mi tía", "llevarle la factura a la tía"))
        assertTrue(Similar.same("Comprar espuma para colchón", "comprar espuma colchon"))
        assertFalse(Similar.same("Comprar espuma para colchón", "Comprar listón"))
        assertFalse(Similar.same("Llamar a Oswaldo", "Llevar material a Oswaldo"))
        assertFalse(Similar.same("", "algo"))
    }

    // ---- compras

    @Test fun shoppingTravelsAsATaskWithItsList() {
        // 0.27: ya no es un filtro de Pendientes (tiene su pestaña, ver V027Test), pero sigue siendo un pendiente con lista
        assertFalse(Agenda.taskView(state.items, today).let { v -> (v.noDate + v.today + v.next + v.late).any { it.id == 6 } })
        val added = AgendaEdit.apply(state, Change("add", "task", -3, mapOf("text" to "jabón", "list" to "compras")), "2026-12-21T10:30:00")
        assertTrue(added.find(Item.Kind.TASK, -3)!!.isShopping)
        val (_, path, body) = AgendaEdit.request(Change("add", "task", -3, mapOf("text" to "jabón", "list" to "compras")))
        assertEquals("/tasks", path); assertEquals("compras", JSONObject(body!!).getString("list"))
        // la copia del teléfono guarda la lista
        assertEquals("compras", Agenda.read(Agenda.write(state))!!.find(Item.Kind.TASK, 6)!!.list)
        assertEquals("compras", Agenda.parse("""{"tasks":{"todo":[{"id":3,"text":"x","list":"compras"}]}}""", null).find(Item.Kind.TASK, 3)!!.list)
    }

    // ---- notas que se mueven

    @Test fun aNoteMovesBeforeAnotherAndCanGoBack() {
        val c = Change("move", "note", 3, mapOf("before" to 1))
        val moved = AgendaEdit.apply(state, c, "2026-12-21T10:30:00")
        assertEquals(listOf(3, 1, 2), moved.notes.map { it.id })
        assertEquals(listOf(Change("move", "note", 3, mapOf("before" to null))), AgendaEdit.inverse(state, c))   // era la última
        assertEquals(listOf(1, 2, 3), AgendaEdit.apply(moved, Change("move", "note", 3, mapOf("before" to null)), "x").notes.map { it.id })
        val (method, path, body) = AgendaEdit.request(c)
        assertEquals("POST", method); assertEquals("/notes/3/move", path); assertEquals(1, JSONObject(body!!).getInt("before"))
        assertFalse(c.touchesAlarms)
    }

    @Test fun notesKeepTheHubOrder() {
        val (_, rest) = Agenda.notesView(listOf(Note(3, "c", "2026-12-01"), Note(1, "a", "2026-12-20")), "")
        assertEquals(listOf(3, 1), rest.map { it.id })
    }

    // ---- historial

    @Test fun historyLinesNewestFirst() {
        val body = """{"items":[{"at":"2026-12-21T09:14:00","what":"creado «junta»","origin":"voz"},
            {"at":"2026-12-21T10:02:00","what":"movido al martes 22 de diciembre a las 10:00","origin":"pantalla"}]}"""
        val lines = History.lines(body)
        assertEquals(2, lines.size)
        assertTrue(lines[0].contains("10:02") && lines[0].contains("movido") && lines[0].endsWith("en la pantalla"))
        assertTrue(lines[1].endsWith("por voz"))
        assertEquals(emptyList<String>(), History.lines("roto"))
    }
}
