package com.aurora

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.32: lo que la interfaz recibe y lo que pide (Interfaz.kt), y deshacer algo recién creado. */
class InterfazTest {
    private val hoy = "2026-12-22"
    private val ahora = "2026-12-22T17:37:00"
    private val s = AgendaState(listOf(
        Item(5, Item.Kind.REMINDER, "Cambiar el filtro", "2026-12-23", "09:00", repeat = "weekly"),
        Item(5, Item.Kind.REMINDER, "Cambiar el filtro", "2026-12-30", "09:00", repeat = "weekly", occurrence = 1),
        Item(41, Item.Kind.TASK, "App de bodega", "2026-12-23", status = Item.Status.DOING),
        Item(71, Item.Kind.TASK, "tortilla", list = "compras", qty = "2 kg", aisle = "Panadería y tortillería", store = "Soriana"),
    ), listOf(Note(61, "Garrafón", "2026-12-21T10:00:00", pin = true)), loaded = true)

    private fun agenda(st: AgendaState = s) = Interfaz.agenda(st, emptyList(), listOf(Suggestion("huevo", "1 kg", "Lácteos y huevo", "", 4)), true, 0, hoy)

    @Test fun cadaCosaLlegaConSuLlaveYSinCamposVacios() {
        val items = agenda().getJSONArray("items")
        assertEquals(listOf("r5", "r5@2026-12-30", "t41"), (0 until items.length()).map { items.getJSONObject(it).getString("id") })
        val r = items.getJSONObject(0)
        assertEquals("Semanal", r.getString("rep"))
        assertFalse(r.has("done") || r.has("note") || r.has("occ"))
        assertTrue(items.getJSONObject(2).getBoolean("doing"))
    }

    @Test fun lasComprasVanAparteConSuPasillo() {
        val c = agenda().getJSONArray("shop").getJSONObject(0)
        assertEquals("t71", c.getString("id")); assertEquals("Tortilla", c.getString("t")); assertEquals(3, c.getInt("o"))
        val u = agenda().getJSONArray("usual").getJSONObject(0)
        assertEquals("Huevo", u.getString("t")); assertEquals("huevo", u.getString("x"))
        assertEquals("Ayer", agenda().getJSONArray("notes").getJSONObject(0).getString("w"))
    }

    @Test fun loNuevoRecibeSuNumeroYLoQueSigueHablaDeEso() {
        var n = 0
        val l = Interfaz.cambios("""[{"op":"add","kind":"note","id":0,"data":{"text":"nueva"}},{"op":"move","kind":"note","id":0,"data":{"before":61}},{"op":"delete","kind":"note","id":62}]""") { --n }
        assertEquals(listOf(-1, -1, 62), l.map { it.id })
        assertEquals(61, l[1].int("before"))
        val st = l.fold(s.copy(notes = s.notes + Note(62, "vieja"))) { a, c -> AgendaEdit.apply(a, c, ahora) }
        assertEquals(listOf("nueva", "Garrafón"), st.notes.map { it.text })
    }

    @Test(expected = IllegalArgumentException::class) fun loQueNoEstaEnElVocabularioNoPasa() { Interfaz.cambios("""[{"op":"sql","kind":"task","id":1}]""") { -1 } }

    @Test fun sinFechaLlegaComoNuloYNoComoTexto() {
        val c = Interfaz.cambios("""[{"op":"schedule","kind":"task","id":41,"data":{"day":null,"time":null}}]""") { -1 }.single()
        assertTrue(c.data.containsKey("day")); assertNull(c.str("day"))
        assertNull(AgendaEdit.apply(s, c, ahora).find(Item.Kind.TASK, 41)!!.day)
    }

    @Test fun lasReglasSeRevisanUnaTrasOtra() {
        val tres = s.copy(items = s.items + Item(42, Item.Kind.TASK, "a") + Item(43, Item.Kind.TASK, "b") + Item(44, Item.Kind.TASK, "c"))
        fun empieza(id: Int) = Change("status", Change.TASK, id, mapOf("status" to "doing"))
        assertNull(Interfaz.problema(tres, listOf(empieza(42), empieza(43)), hoy, ahora))
        assertNotNull(Interfaz.problema(tres, listOf(empieza(42), empieza(43), empieza(44)), hoy, ahora))   // la cuarta en curso
        val madrugada = Change("reschedule", Change.REMINDER, 5, mapOf("day" to "2026-12-24", "time" to "03:00"))
        assertNotNull(Interfaz.problema(s, listOf(madrugada), hoy, ahora))
        assertNull(Interfaz.problema(s, listOf(madrugada.with("confirm_early", true)), hoy, ahora))
    }

    @Test fun deshacerLoRecienCreadoEncuentraSuNumero() {
        val alta = Change("add", Change.TASK, -3, mapOf("text" to "Lavar el coche"))
        assertNull(AgendaEdit.created(s, s, alta))
        val otra = s.copy(items = s.items + Item(90, Item.Kind.TASK, "Otra cosa") + Item(91, Item.Kind.TASK, "Lavar el coche"))
        assertEquals(91, AgendaEdit.created(s, otra, alta))
        // el hub separó la cantidad: el texto ya no es el mismo, pero es lo único nuevo
        val compra = Change("add", Change.TASK, -4, mapOf("text" to "2 kg de limón", "list" to "compras"))
        assertEquals(92, AgendaEdit.created(s, s.copy(items = s.items + Item(92, Item.Kind.TASK, "limón", list = "compras", qty = "2 kg")), compra))
        // dos cosas nuevas y ninguna se llama igual: no se borra a ciegas
        assertNull(AgendaEdit.created(s, s.copy(items = s.items + Item(93, Item.Kind.TASK, "x") + Item(94, Item.Kind.TASK, "y")), alta))
        assertEquals(70, AgendaEdit.created(s, s.copy(notes = listOf(Note(70, "nueva")) + s.notes), Change("add", Change.NOTE, -5, mapOf("text" to "nueva"))))
    }

    /** 0.35: al ordenar se puede estirar el bloque: la duración llega al hub, se ve en la pantalla y «Regresar» la devuelve. */
    @Test fun laDuracionVaYRegresa() {
        for ((kind, op, id) in listOf(Triple("task", "schedule", 41), Triple("reminder", "reschedule", 5))) {
            val c = Interfaz.cambios("""[{"op":"$op","kind":"$kind","id":$id,"data":{"day":"2026-12-24","time":"18:15","dur":75}}]""") { -1 }.single()
            assertEquals(75, JSONObject(AgendaEdit.request(c).third!!).getInt("dur"))
            val k = if (kind == "task") Item.Kind.TASK else Item.Kind.REMINDER
            val n = AgendaEdit.apply(s, c, ahora)
            assertEquals(75, Interfaz.item(n.find(k, id)!!).getInt("dur"))
            val v = AgendaEdit.inverse(s, c).fold(n) { a, x -> AgendaEdit.apply(a, x, ahora) }.find(k, id)!!
            assertEquals("2026-12-23", v.day); assertEquals(30, v.minutes)
        }
        // sin tocar la duración no se manda ninguna
        assertFalse(AgendaEdit.inverse(s, Change("schedule", "task", 41, mapOf("day" to hoy))).single().data.containsKey("dur"))
    }

    @Test fun gemeloIgnoraComprasYLoHecho() {
        assertEquals(5, Interfaz.gemelo(s, "cambiar el filtro")?.id)
        assertNull(Interfaz.gemelo(s, "tortilla"))
    }

    @Test fun lasCitasDeTodoElDiaNoTraenHora() {
        val a = Interfaz.citas("2026-12", listOf(AgendaEvent("Dentista", "2026-12-23T16:00", false, "Consultorio 4", 60), AgendaEvent("Navidad", "2026-12-25T00:00", true, "")))
        assertEquals("16:00", a.getJSONObject(0).getString("time")); assertEquals(60, a.getJSONObject(0).getInt("dur"))
        assertFalse(a.getJSONObject(1).has("time")); assertEquals("e2026-12-1", a.getJSONObject(1).getString("id"))
    }

    @Test fun reciboDiceConQueOperacionSeHizo() {
        val a = Interfaz.recibo(listOf(UiOp("added", "reminder", 5)), s, hoy)
        val l: JSONObject = a.getJSONObject(0)
        assertEquals("added", l.getString("op")); assertEquals("Mañana · 09:00", l.getString("when")); assertEquals("r5", l.getString("key"))
    }

    @Test fun losCentavosSoloSiHay() { assertEquals("$3,258", Interfaz.dinero("$3,258.00")); assertEquals("$3,258.15", Interfaz.dinero("$3,258.15")) }

    @Test fun laLetraSumaLaDelTelefonoYTieneTope() {
        assertEquals(100, TextScale.percent(0, 1f)); assertEquals(115, TextScale.percent(1, 1f)); assertEquals(145, TextScale.percent(2, 1.3f)); assertEquals(85, TextScale.percent(0, .7f))
    }
}
