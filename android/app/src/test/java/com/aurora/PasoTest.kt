package com.aurora

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.35: el botón listo de un pendiente: a quién, a qué número y que no se pierda en el camino del hub a la pantalla. */
class PasoTest {
    private val hoy = "2026-12-30"
    private val ahora = "2026-12-30T10:00:00"

    // ---------------------------------------------------------------- números

    @Test fun losNumerosDeMexicoQuedanCon52YDiezDigitos() {
        for (n in listOf("55 1234 5678", "(55) 1234-5678", "01 55 1234 5678", "044 55 1234 5678", "045 5512345678", "+52 55 1234 5678",
                         "+52 1 55 1234 5678", "52 55 1234 5678", "5215512345678", "0052 55 1234 5678", "55 1234 5678,,12"))
            assertEquals(n, "525512345678", Telefono.internacional(n))
    }

    @Test fun losDeOtroPaisSeRespetan() {
        assertEquals("15125550100", Telefono.internacional("+1 (512) 555-0100"))
        assertEquals("34600111222", Telefono.internacional("0034 600 111 222"))
    }

    @Test fun siFaltaLaLadaNoSeAdivina() {
        for (n in listOf("", "1234 5678", "911", "*611", "555123", "15125550100", "+52 1234", "+52 2 55 1234 5678", "0551234567", "+0123456789", "800-FLORES", "1234567890123456"))
            assertNull(n, Telefono.internacional(n))
    }

    // ---------------------------------------------------------------- a quién

    private val gente = listOf(Contacto(1, "Ana Ruiz", "55 1111 1111"), Contacto(2, "Ana", "(999) 222-2222"), Contacto(2, "Ana", "999 222 3333"),
        Contacto(3, "Beto Taller", "55 3333 3333"), Contacto(4, "Luis", "55 4444 4444"), Contacto(5, "Luís", "55 5555 5555"),
        Contacto(6, "Carla", "55 6666 6666"), Contacto(7, "carla", "+52 1 55 6666 6666"), Contacto(8, "Eva Mora", "1"), Contacto(9, "Eva Paz", "2"))

    private fun no(who: String) = (PasoContacto.elige(who, gente) as PasoContacto.Quien.No).porque

    @Test fun conElNombreExactoYUnicoSeEscribe() {
        assertEquals(PasoContacto.Quien.Uno("Ana", listOf("(999) 222-2222", "999 222 3333")), PasoContacto.elige(" ana ", gente))
        assertEquals("Ana Ruiz", (PasoContacto.elige("ANA RUIZ", gente) as PasoContacto.Quien.Uno).nombre)
        assertEquals(listOf("55 1234 5678"), (PasoContacto.elige("55 1234 5678", emptyList()) as PasoContacto.Quien.Uno).numeros)
    }

    @Test fun laMismaPersonaGuardadaDosVecesSigueSiendoUna() = assertEquals("Carla", (PasoContacto.elige("Carla", gente) as PasoContacto.Quien.Uno).nombre)

    @Test fun siNoEsExactoOHayDosSeDicenLosCandidatos() {
        assertTrue(no("Beto").contains("Beto Taller"))                                      // uno solo parecido: tampoco se adivina
        assertTrue(no("Luis").let { it.contains("55 4444 4444") && it.contains("55 5555 5555") })   // dos personas con el mismo nombre
        assertTrue(no("Eva").let { it.contains("Eva Mora") && it.contains("Eva Paz") })
        assertTrue(no("Zoe").contains("No encontré"))
    }

    @Test fun unPasoIncompletoODesconocidoNoSeHace() {
        assertNull(Paso("message", "Ana", "Hola").falta())
        assertNull(Paso("call", "Ana").falta())
        listOf(Paso("message", "Ana"), Paso("call", ""), Paso("navigate", ""), Paso("pagar", "Ana", "x")).forEach { assertTrue("$it", it.falta() != null) }
        assertNull(Paso.de(JSONObject("""{"kind":"pagar","who":"Ana"}""")))
        assertNull(Paso.de(null))
    }

    /** Comprar y agendar los hace la pantalla (la lista de compras, elegir el día): pasan, y no necesitan a nadie. */
    @Test fun comprarYAgendarLleganALaPantallaPeroNoSonDelTelefono() {
        assertEquals("shop", Paso.de(JSONObject("""{"kind":"shop","text":"Leche","label":"A la lista"}"""))?.kind)
        assertEquals("appointment", Paso.de(JSONObject("""{"kind":"appointment","label":"Elegir día"}"""))?.kind)
        assertFalse(Paso("shop", "").delTelefono)
        assertTrue(Paso("call", "Ana").delTelefono)
    }

    // ---------------------------------------------------------------- del hub a la pantalla, y sin conexión

    private val board = """{"overdue":[],"reminders":[],"tasks":{"todo":[
        {"id":7,"text":"Confirmar la cita","day":"2026-12-31","time":"09:00","suggested":true,"step":{"kind":"message","who":"Ana","text":"¿Sigue en pie?","label":"Escríbele a Ana"}},
        {"id":8,"text":"Barrer","step":null},{"id":9,"text":"Raro","step":{"kind":"volar","who":"x"}}],"doing":[],"done":[]}}"""
    private fun tarea(s: AgendaState, id: Int = 7) = s.find(Item.Kind.TASK, id)!!

    @Test fun laFechaSugeridaYElPasoLleganALaPantalla() {
        val s = Agenda.parse(board, null)
        val o = Interfaz.item(tarea(s))
        assertTrue(o.getBoolean("suggested"))
        assertEquals("message", o.getJSONObject("step").getString("kind"))
        assertEquals("Ana", o.getJSONObject("step").getString("who"))
        assertEquals("¿Sigue en pie?", o.getJSONObject("step").getString("text"))
        assertEquals("Escríbele a Ana", o.getJSONObject("step").getString("label"))
        listOf(8, 9).forEach { Interfaz.item(tarea(s, it)).let { i -> assertFalse(i.has("step") || i.has("suggested")) } }
    }

    @Test fun seGuardanEnElTelefonoYLaCopiaVieja_sinEsosCampos_sigueAbriendo() {
        val s = Agenda.parse(board, null)
        assertEquals(s, Agenda.read(Agenda.write(s)))
        val vieja = JSONObject(Agenda.write(s))
        val items = vieja.getJSONArray("items")
        (0 until items.length()).forEach { items.getJSONObject(it).apply { remove("suggested"); remove("step") } }
        val leida = Agenda.read(vieja.toString())!!
        assertEquals(3, leida.items.size)
        assertFalse(tarea(leida).suggested); assertNull(tarea(leida).step)
    }

    @Test fun moverloQuitaLoSugeridoYDejaElPaso() {
        val s = Agenda.parse(board, null)
        val movida = tarea(AgendaEdit.apply(s, Change("schedule", Change.TASK, 7, mapOf("day" to "2026-12-31", "time" to "11:00")), ahora))
        assertFalse(movida.suggested); assertEquals("Ana", movida.step?.who)
        assertTrue(tarea(AgendaEdit.apply(s, Change("top", Change.TASK, 7, mapOf("on" to true)), ahora)).suggested)   // lo demás no la confirma
        assertFalse(Interfaz.item(movida).has("suggested"))
    }

    /** Sin la PC, el teléfono pone sus propias alarmas: una fecha que solo sugirió Aurora no debe sonar como si él la hubiera puesto. */
    @Test fun loSugeridoNoSuenaSinConexion() {
        val s = Agenda.parse(board, null)
        assertTrue(AgendaEdit.alarms(s, "2026-12-30T08:00:00", "2027-01-05").isEmpty())
        val suya = AgendaEdit.apply(s, Change("schedule", Change.TASK, 7, mapOf("day" to "2026-12-31", "time" to "11:00")), ahora)
        assertEquals(1, AgendaEdit.alarms(suya, "2026-12-30T08:00:00", "2027-01-05").size)
    }

    @Test fun alRecogerOrdenesDiceSiVaManejando() {
        assertTrue(Ordenes.ruta(20, coche = true).let { it.startsWith("/commands?wait=20&ack=") && it.endsWith("&coche=true") })
        assertTrue(Ordenes.ruta(0, coche = false).endsWith("&coche=false"))
    }

    @Test fun unRecordatorioTambienLosTrae() {
        val s = Agenda.parse("""{"reminders":[{"id":3,"text":"Taller","due":"${hoy}T18:00:00","suggested":true,"step":{"kind":"navigate","who":"Taller Ruiz"}}]}""", null)
        val r = s.find(Item.Kind.REMINDER, 3)!!
        assertTrue(r.suggested); assertEquals(Paso("navigate", "Taller Ruiz"), r.step)
        assertFalse(AgendaEdit.apply(s, Change("reschedule", Change.REMINDER, 3, mapOf("day" to hoy, "time" to "19:00")), ahora).find(Item.Kind.REMINDER, 3)!!.suggested)
    }
}
