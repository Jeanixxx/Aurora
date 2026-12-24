package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.33: hablar con Aurora presionando un botón (el de encendido o el de los audífonos), sin decir la palabra. */
class CarSessionBotonTest {
    private class Mundo(val rutaAlInstante: Boolean = true) {
        val log = mutableListOf<String>()
        val estados = mutableListOf<CarState>()
        val dicho = mutableListOf<String>()
        var texto: ((String?) -> Unit)? = null
        var error: ((String) -> Unit)? = null
        var frase: ((String) -> Unit)? = null
        var hub: ((String, Boolean) -> Unit)? = null
        var callada: (() -> Unit)? = null
        var ruta: (() -> Unit)? = null
        var palabra: (() -> Unit)? = null

        val s = CarSession(
            object : WakeEngine { override fun start(onWake: () -> Unit) { log += "palabra"; palabra = onWake }; override fun stop() { log += "palabra.no" } },
            object : SpeechInput {
                override fun listen(onText: (String?) -> Unit, onError: (String) -> Unit) { log += "escucha"; texto = onText; error = onError }
                override fun cancel() { log += "escucha.no" }
            },
            object : HubPort {
                override fun ask(text: String, done: (String, Boolean) -> Unit) { hub = done }
                override fun askStreaming(text: String, onSentence: (String) -> Unit, done: (String, Boolean) -> Unit) { log += "hub:$text"; frase = onSentence; hub = done }
            },
            object : Speaker { override fun say(text: String, done: () -> Unit) { dicho += text; callada = done }; override fun stop() { log += "voz.no" } },
            object : AudioFocusPort { override fun acquire() { log += "foco" }; override fun release() { log += "foco.no" } },
            object : Cue { override fun beep() { log += "tono" } },
            object : RutaMic {
                override fun abre(listo: () -> Unit) { log += "ruta"; if (rutaAlInstante) listo() else ruta = listo }
                override fun cierra() { log += "ruta.no" }
            },
        ) { estados += it }

        fun veces(x: String) = log.count { it == x }
    }

    @Test fun elBotonEscuchaSinLaPalabraYAlFinalSeApaga() {
        val m = Mundo()
        m.s.press()
        assertEquals(CarState.LISTENING, m.s.state)
        m.texto!!("qué hora es"); m.hub!!("Son las tres.", false)
        assertEquals(listOf("Son las tres."), m.dicho)
        m.callada!!()
        assertEquals(CarState.STOPPED, m.s.state)
        assertEquals(0, m.veces("palabra"))   // nunca se queda esperando la palabra
        assertTrue(m.log.contains("foco.no"))
    }

    @Test fun esperaAQueElMicrofonoDeLosAudifonosEsteListo() {
        val m = Mundo(rutaAlInstante = false)
        m.s.press()
        assertEquals(CarState.THINKING, m.s.state)
        assertFalse(m.log.contains("tono")); assertFalse(m.log.contains("escucha"))
        m.ruta!!()
        assertEquals(CarState.LISTENING, m.s.state)
        assertTrue(m.log.indexOf("foco") < m.log.indexOf("ruta"))      // la música se calla antes
        assertTrue(m.log.indexOf("tono") < m.log.indexOf("escucha"))   // el tono avisa que ya se puede hablar
        m.ruta!!()                                                      // un aviso repetido no abre dos veces
        assertEquals(1, m.veces("escucha"))
    }

    @Test fun cierraElMicrofonoAntesDePensarYHablar() {
        val m = Mundo()
        m.s.press(); m.texto!!("hola")
        assertTrue(m.log.indexOf("ruta.no") in 0 until m.log.indexOf("hub:hola"))
    }

    @Test fun enModoCocheElBotonAhorraLaPalabraYVuelveAEsperarla() {
        val m = Mundo()
        m.s.start(); m.s.press()
        assertEquals(CarState.LISTENING, m.s.state)
        m.texto!!("hola"); m.hub!!("Hola.", false); m.callada!!()
        assertEquals(CarState.WAITING, m.s.state)
        assertEquals(2, m.veces("palabra"))
    }

    @Test fun presionarMientrasHablaLaInterrumpeYEscucha() {
        val m = Mundo()
        m.s.press(); m.texto!!("cuéntame algo"); m.frase!!("Había una vez.")
        assertEquals(CarState.SPEAKING, m.s.state)
        val viejaFrase = m.frase!!; val viejoCierre = m.hub!!; val viejaVoz = m.callada!!
        m.s.press()
        assertTrue(m.log.contains("voz.no"))
        assertEquals(CarState.LISTENING, m.s.state)
        viejaFrase("Y entonces."); viejoCierre("Había una vez. Y entonces.", false); viejaVoz()   // lo de antes llega tarde
        assertEquals(listOf("Había una vez."), m.dicho)
        assertEquals(CarState.LISTENING, m.s.state)
        m.texto!!("mejor dime la hora"); m.hub!!("Las tres.", false)
        assertEquals("Las tres.", m.dicho.last())
    }

    @Test fun interrumpirMientrasAbreElMicrofonoNoDejaHablarALaRespuestaVieja() {
        val m = Mundo(rutaAlInstante = false)
        m.s.press(); m.ruta!!(); m.texto!!("cuéntame algo"); m.frase!!("Había una vez.")
        val viejaFrase = m.frase!!; val viejoCierre = m.hub!!
        m.s.press()
        viejaFrase("Y entonces."); viejoCierre("Todo.", false)
        assertEquals(listOf("Había una vez."), m.dicho)
        m.ruta!!()
        assertEquals(CarState.LISTENING, m.s.state)
    }

    @Test fun presionarDosVecesNoEmpiezaDosConversaciones() {
        val m = Mundo()
        m.s.press(); m.s.press()
        assertEquals(1, m.veces("escucha"))
        m.texto!!("hola"); m.s.press()   // pensando
        assertEquals(1, m.veces("escucha"))
        assertEquals(CarState.THINKING, m.s.state)
    }

    @Test fun siNoOyeNadaLoDiceYSeApaga() {
        val m = Mundo()
        m.s.press(); m.texto!!(null)
        assertEquals(1, m.dicho.size)
        assertTrue(m.dicho[0].startsWith("No te oí"))
        m.callada!!()
        assertEquals(CarState.STOPPED, m.s.state)
    }

    @Test fun siEsperaUnSiVuelveAEscucharSinOtroBoton() {
        val m = Mundo()
        m.s.press(); m.texto!!("dile a mi jefe que llego tarde"); m.hub!!("¿Lo envío?", true); m.callada!!()
        assertEquals(CarState.LISTENING, m.s.state)
        assertEquals(2, m.veces("ruta"))
        m.texto!!("sí"); m.hub!!("Enviado.", false); m.callada!!()
        assertEquals(CarState.STOPPED, m.s.state)
    }

    @Test fun presionarMientrasPreguntaDejaContestarDeUnaVez() {
        val m = Mundo()
        m.s.press(); m.texto!!("dile que voy"); m.hub!!("¿Lo envío?", true)
        m.s.press()
        assertEquals(CarState.LISTENING, m.s.state)
        m.texto!!(null)   // y si luego se calla, Aurora pregunta si sigue ahí en vez de abandonar la pregunta
        assertEquals("¿Sigues ahí? Te escucho.", m.dicho.last())
    }

    @Test fun siSeVanLosAudifonosCancelaSinHablarPorLaBocina() {
        for (hasta in listOf("escuchando", "pensando", "hablando")) {
            val m = Mundo()
            m.s.press()
            if (hasta != "escuchando") m.texto!!("cuéntame algo")
            if (hasta == "hablando") m.frase!!("Había una vez.")
            val antes = m.dicho.size
            val frase = m.frase; val cierre = m.hub
            m.s.sinAudifonos()
            assertEquals(hasta, CarState.STOPPED, m.s.state)
            frase?.invoke("Tarde."); cierre?.invoke("Tarde.", false)
            assertEquals(hasta, antes, m.dicho.size)
            assertTrue(hasta, m.log.containsAll(listOf("escucha.no", "voz.no", "ruta.no", "foco.no")))
        }
    }

    @Test fun enModoCocheSinAudifonosSigueEsperandoLaPalabra() {
        val m = Mundo()
        m.s.start(); m.s.sinAudifonos()
        assertEquals(1, m.veces("palabra"))   // esperando no había nada que cancelar
        m.s.press(); m.s.sinAudifonos()
        assertEquals(CarState.WAITING, m.s.state)
        assertEquals(2, m.veces("palabra"))
    }

    @Test fun unMicrofonoQueAbreTardeYaNoEscucha() {
        val m = Mundo(rutaAlInstante = false)
        m.s.press()
        val tarde = m.ruta!!
        m.s.sinAudifonos()
        tarde()
        assertEquals(0, m.veces("escucha"))
        assertEquals(CarState.STOPPED, m.s.state)
    }

    @Test fun encenderElModoCocheAMediaConversacionLaDejaEsperandoLaPalabra() {
        val m = Mundo()
        m.s.press(); m.s.start()
        assertEquals(CarState.LISTENING, m.s.state)   // no corta lo que se estaba diciendo
        m.texto!!("hola"); m.hub!!("Hola.", false); m.callada!!()
        assertEquals(CarState.WAITING, m.s.state)
    }

    @Test fun unToqueEnLaPantallaLaCallaYTermina() {
        val m = Mundo()
        m.s.press(); m.texto!!("cuéntame algo"); m.frase!!("Había una vez."); m.s.hush()
        assertEquals(CarState.STOPPED, m.s.state)
    }
}
