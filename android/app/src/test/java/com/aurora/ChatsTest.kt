package com.aurora

import com.aurora.Chats.Chat
import com.aurora.Chats.Eleccion
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.35: un mensaje confirmado solo llega al chat que se nombró, nunca a uno que se le parece. */
class ChatsTest {
    private var ahora = 1_000L
    private val c = Chats<String> { ahora }
    private val wa = "com.whatsapp"; private val tg = "org.telegram.messenger"
    private val nombres = { p: String -> if (p == wa) "WhatsApp" else "Telegram" }
    private fun uno(nombre: String, app: String = "") = (c.elige(nombre, app) as? Eleccion.Uno)?.valor

    @Test fun anaNoTerminaEnLaFiestaDeAna() {
        c.guarda("1", Chat(wa, "Fiesta de Ana (grupo)", true), "grupo")
        val e = c.elige("Ana")
        assertTrue(e is Eleccion.Ninguno)
        val motivo = Chats.motivo("Ana", e, nombres)
        assertTrue(motivo, motivo.contains("Fiesta de Ana (grupo) (grupo, WhatsApp)") && motivo.contains("No envié nada"))
        c.guarda("2", Chat(wa, "Ana", false), "ana")
        assertEquals("ana", uno("Ana"))
    }

    @Test fun mayusculasAcentosYEspaciosNoCuentan() {
        c.guarda("1", Chat(wa, "Mamá  Rosa\u200E", false), "x")
        assertEquals("x", uno(" mama rosa "))
        assertEquals(null, uno("mama"))
        assertEquals(null, uno(""))
    }

    @Test fun elGrupoSigueSiendoElMismoAunqueCambieLaCuentaDeMensajes() {
        c.guarda("1", Chat(wa, "Taller (4 mensajes)", true), "x")
        assertEquals("x", uno("Taller (3 mensajes)"))
        assertEquals("x", uno("taller"))
    }

    @Test fun dosAppsConElMismoChatNoSePisanNiSeAdivina() {
        c.guarda("1", Chat(wa, "Ana", false), "wa"); c.guarda("2", Chat(tg, "ana", false), "tg")
        val e = c.elige("Ana")
        assertTrue(e is Eleccion.Varios)
        val m = Chats.motivo("Ana", e, nombres)
        assertTrue(m, m.contains("WhatsApp") && m.contains("Telegram"))
        assertEquals("wa", uno("Ana", wa)); assertEquals("tg", uno("Ana", tg))
        assertEquals(null, uno("Ana", "com.otra"))
    }

    @Test fun dosPersonasIgualesEnLaMismaAppTampoco() {
        c.guarda("1", Chat(wa, "Ana", false, "521"), "una"); c.guarda("2", Chat(wa, "Ana", false, "522"), "otra")
        assertTrue(c.elige("Ana") is Eleccion.Varios)
        c.guarda("3", Chat(wa, "Luis", false), "persona"); c.guarda("4", Chat(wa, "Luis", true), "grupo")
        assertTrue(c.elige("Luis", wa) is Eleccion.Varios)
    }

    @Test fun variosAvisosDelMismoChatSonUnoYGanaElMasNuevoEnLaBarra() {
        c.guarda("1", Chat(wa, "Ana", false, "521"), "viejo"); c.guarda("2", Chat(wa, "Ana", false, "521"), "nuevo")
        assertEquals("nuevo", uno("Ana"))
        c.quita("2")
        assertEquals("viejo", uno("Ana"))
        assertEquals(1, c.lista().size)
    }

    @Test fun loQueYaNoSirveSeOlvida() {
        c.guarda("1", Chat(wa, "Ana", false), "x"); c.guarda("2", Chat(wa, "Luis", false), "y")
        c.olvida("1")
        assertEquals(listOf("Luis"), c.lista().map { it.nombre })
        c.barra(emptySet())                        // la abriste en WhatsApp: su botón todavía sirve un rato
        ahora += Chats.GRACIA; assertEquals("y", uno("Luis"))
        ahora += 1; assertEquals(null, uno("Luis")); assertEquals(0, c.lista().size)
        c.guarda("2", Chat(wa, "Luis", false), "z"); assertEquals("z", uno("Luis"))
    }

    @Test fun laOrdenChatsDiceAppYGrupo() {
        c.guarda("1", Chat(wa, "Ana", false), "x"); c.guarda("2", Chat(tg, "Taller", true), "y")
        val a = JSONArray(Chats.json(c.lista(), nombres))
        assertEquals(2, a.length())
        a.getJSONObject(0).let { assertEquals("Taller", it.getString("chat")); assertEquals(tg, it.getString("app")); assertEquals("Telegram", it.getString("app_name")); assertTrue(it.getBoolean("group")) }
        assertEquals("[]", Chats.json(emptyList(), nombres))
    }
}
