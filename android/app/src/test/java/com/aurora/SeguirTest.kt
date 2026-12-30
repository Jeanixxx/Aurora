package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.35: después de contestar por voz, Aurora sigue escuchando un poco sin que la llames otra vez. */
class SeguirTest {
    private class Mundo(var ms: Long = 8000, val coche: Boolean = true) {
        val log = mutableListOf<String>()
        val dicho = mutableListOf<String>()
        var texto: ((String?) -> Unit)? = null
        var error: ((String) -> Unit)? = null
        var hub: ((String, Boolean) -> Unit)? = null
        var callada: (() -> Unit)? = null
        var palabra: (() -> Unit)? = null
        val s = CarSession(
            object : WakeEngine { override fun start(onWake: () -> Unit) { log += "palabra"; palabra = onWake }; override fun stop() {} },
            object : SpeechInput {
                override fun listen(onText: (String?) -> Unit, onError: (String) -> Unit) { log += "escucha"; texto = onText; error = onError }
                override fun listenCorto(ms: Long, onText: (String?) -> Unit, onError: (String) -> Unit) { log += "corto:$ms"; texto = onText; error = onError }
                override fun cancel() {}
            },
            object : HubPort { override fun ask(text: String, done: (String, Boolean) -> Unit) { log += "hub:$text"; hub = done } },
            object : Speaker { override fun say(text: String, done: () -> Unit) { dicho += text; callada = done }; override fun stop() {} },
            object : AudioFocusPort { override fun acquire() {}; override fun release() { log += "foco.no" } },
            object : Cue { override fun beep() { log += "tono" } },
            SinRuta, { ms },
        ) {}
        init { if (coche) { s.start(); palabra!!() } else s.press() }
        fun turno(dices: String, contesta: String, espera: Boolean = false) { texto!!(dices); hub!!(contesta, espera); callada!!() }
        fun veces(x: String) = log.count { it == x }
    }

    @Test fun sigueEscuchandoSinPalabraNiOtroTono() {
        val m = Mundo()
        m.turno("qué hora es", "Son las tres.")
        assertEquals(CarState.LISTENING, m.s.state)
        assertEquals(1, m.veces("corto:8000")); assertEquals(1, m.veces("tono")); assertEquals(1, m.veces("palabra"))
        m.turno("y mañana qué tengo", "Nada.")
        assertEquals(1, m.veces("hub:y mañana qué tengo"))
    }

    @Test fun seCierraCalladaConSilencioRuidoODespedida() {
        for (fin in listOf<Mundo.() -> Unit>({ texto!!(null) }, { texto!!("  ") }, { error!!("No te escuché") }, { texto!!("Gracias.") }, { texto!!("eso es todo") })) for (coche in listOf(true, false)) {
            val m = Mundo(coche = coche)
            m.turno("hola", "Hola."); m.fin()
            assertEquals(if (coche) CarState.WAITING else CarState.STOPPED, m.s.state)
            assertEquals(listOf("Hola."), m.dicho)                      // ni «¿sigues ahí?» ni «no te oí»
            assertEquals(1, m.log.count { it.startsWith("hub:") })
            assertTrue(m.log.contains("foco.no"))
        }
    }

    @Test fun conUnaPreguntaPendienteYaYListoSonLaRespuesta() {
        val m = Mundo()
        m.turno("dile que voy", "¿Lo envío?", true)
        assertEquals(2, m.veces("escucha")); assertEquals(2, m.veces("tono"))   // esperando respuesta, como siempre: con tono y sin prisa
        m.texto!!("listo")
        assertEquals(1, m.veces("hub:listo"))
        val sin = Mundo()   // el hub no la marcó, pero la frase termina preguntando
        sin.turno("tengo que ir al banco", "Va. ¿Te lo anoto?"); sin.texto!!("ya")
        assertEquals(1, sin.veces("hub:ya"))
    }

    @Test fun trasUnaPreguntaConSilencioNoSeQuedaDespuesDeDespedirse() {
        val m = Mundo()
        m.turno("dile que voy", "¿Lo envío?", true)
        m.texto!!(null); m.callada!!(); m.texto!!(null); m.callada!!()
        assertEquals(CarState.WAITING, m.s.state)
        assertEquals(0, m.veces("corto:8000"))
    }

    @Test fun conRuidoQueParecePalabrasTambienTermina() {
        val m = Mundo()
        m.texto!!("hola"); var vueltas = 0
        while (vueltas < 50) { m.hub!!("No entendí.", false); m.callada!!(); if (m.s.state != CarState.LISTENING) break; vueltas++; m.texto!!("ruido $vueltas") }
        assertEquals(CarSession.MAX_FOLLOW_UPS, vueltas)
        assertEquals(CarState.WAITING, m.s.state)
        m.palabra!!(); m.turno("hola", "Hola.")   // la siguiente conversación empieza de cero
        assertEquals(CarState.LISTENING, m.s.state)
    }

    @Test fun elResumenYLosErroresNoAbrenElMicrofono() {
        val m = Mundo(); m.texto!!(null)
        m.s.greet("Buenos días."); m.callada!!()
        assertEquals(CarState.WAITING, m.s.state)
        m.palabra!!(); m.error!!("El micrófono falló"); m.callada!!()
        assertEquals(CarState.WAITING, m.s.state)
        assertEquals(0, m.veces("corto:8000"))
    }

    @Test fun apagadoTodoSigueComoAntes() {
        val m = Mundo(ms = 0); m.turno("hola", "Hola.")
        assertEquals(CarState.WAITING, m.s.state)
    }

    @Test fun cuantoEspera() {
        assertEquals(5000, Seguir.ms(true, coche = false, audifonos = false, musica = false))
        assertEquals(8000, Seguir.ms(true, coche = true, audifonos = false, musica = false))
        assertEquals(8000, Seguir.ms(true, coche = false, audifonos = true, musica = false))
        assertEquals(0, Seguir.ms(false, coche = true, audifonos = true, musica = false))
        assertEquals(0, Seguir.ms(true, coche = true, audifonos = true, musica = true))   // oiría la canción
    }

    @Test fun lasDespedidasSonFrasesCompletas() {
        for (t in listOf("Gracias", "¡Muchas gracias, Aurora!", "eso es todo", "Ya.", "nada más", "Listo, gracias", "listo", "no, gracias", "ya es todo", "ok")) assertTrue(t, Seguir.despedida(t))
        for (t in listOf("", "ya llegó mi mamá", "nada más agrega leche", "gracias por anotar eso, ahora pon música", "todo", "no olvides el banco")) assertFalse(t, Seguir.despedida(t))
    }

    @Test fun elOidoPropioSeRindeAlTiempoPedido() {
        val g = UtteranceGate(startTimeoutMs = 5000); var ms = 0
        while (g.feed(false, 32) == UtteranceGate.Step.WAITING) ms += 32
        assertTrue(ms in 4900..5000)
    }
}
