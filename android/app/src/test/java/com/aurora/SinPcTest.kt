package com.aurora

import com.aurora.SinPc.Orden
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalTime

/** 0.35: con la PC apagada, Aurora todavía pausa, cambia de canción, llama y dice la hora; lo demás sigue su camino. */
class SinPcTest {
    private class Tel : SinPc.Manos {
        val log = mutableListOf<String>()
        var musica = true to "ok"
        var volumen: Boolean? = true
        var contactos: List<String>? = listOf("Rosa Pérez", "Rosa López", "Taller Prueba")
        var llamo = true to "ok|nombre=Taller Prueba"
        override fun musica(accion: String): Pair<Boolean, String> { log += accion; return musica }
        override fun volumen(subir: Boolean): Boolean? { log += "volumen:$subir"; return volumen }
        override fun linterna(prende: Boolean): Boolean { log += "linterna:$prende"; return true }
        override fun contacto(quien: String) = contactos?.let { ContactMatch.pick(quien, it) }
        override fun llama(quien: String): Pair<Boolean, String> { log += "llama:$quien"; return llamo }
        override fun anota(texto: String, tarea: Boolean): Boolean { log += (if (tarea) "tarea:" else "nota:") + texto; return true }
    }

    private val tel = Tel()
    private var ms = 0L
    private val s = SinPc(tel, { LocalTime.of(15, 5) }, { ms })

    @Test fun entiendeLasFrasesDeLaMusica() {
        for (t in listOf("Pausa.", "Aurora, pausa la música", "ponle pausa", "quita la música por favor", "para la canción", "Para")) assertEquals(t, Orden.Media("pause"), SinPc.entiende(t))
        for (t in listOf("pon música", "Pon la música", "sigue", "sigue con la música", "ponme algo de música", "dale play", "continúa")) assertEquals(t, Orden.Media("play"), SinPc.entiende(t))
        for (t in listOf("siguiente", "siguiente canción", "cambia de canción", "cámbiale a la canción", "pasa la canción", "otra canción", "la que sigue", "sáltate esta canción")) assertEquals(t, Orden.Media("next"), SinPc.entiende(t))
        for (t in listOf("anterior", "la canción anterior", "pon la anterior", "regresa a la canción")) assertEquals(t, Orden.Media("previous"), SinPc.entiende(t))
        for (t in listOf("súbele", "sube el volumen", "más fuerte")) assertEquals(t, Orden.Volumen(true), SinPc.entiende(t))
        for (t in listOf("bájale", "baja el volumen", "bájale a la música")) assertEquals(t, Orden.Volumen(false), SinPc.entiende(t))
    }

    @Test fun loDemasNoSeAdivina() {
        for (t in listOf("", "pausa el recordatorio de mañana", "sube el recibo", "pon música de los ochenta", "cancela la cita", "la siguiente semana qué tengo", "sigue lloviendo",
                         "baja las compras de la lista", "cómo viene mi día", "sí", "apaga la luz", "llama la atención", "qué hora tiene la junta", "borra la nota")) assertNull(t, SinPc.entiende(t))
    }

    @Test fun preguntaAntesDeLlamarYSoloLlamaConUnSiClaro() {
        assertEquals(SinPc.Respuesta("¿Llamo a Taller Prueba?", pregunta = true), s.responde("llámale al taller"))
        assertTrue(tel.log.isEmpty())
        assertEquals("Llamando a Taller Prueba.", s.antes("Sí", sinPc = true)!!.texto)
        assertEquals(listOf("llama:Taller Prueba"), tel.log)
        assertNull(s.antes("sí", sinPc = true))   // ya se usó: otro «sí» no llama otra vez
    }

    @Test fun unNoOUnaDudaNoLlaman() {
        s.responde("llama a taller"); assertEquals("Está bien, no llamo.", s.antes("no, gracias", true)!!.texto)
        s.responde("llama a taller")
        assertTrue(s.antes("este", true)!!.pregunta)          // no se entendió: pregunta una vez más
        assertNull(s.antes("mmm", true))                      // y luego lo suelta
        s.responde("llama a taller"); assertEquals("En pausa.", s.antes("pausa", true)!!.texto)
        s.responde("llama a taller"); ms += SinPc.ESPERA + 1; assertNull(s.antes("sí", true))   // un «sí» de más tarde es de otra cosa
        assertFalse(tel.log.any { it.startsWith("llama") })
    }

    @Test fun elSiEsParaLaLlamadaAunqueLaPcYaHayaVuelto() {
        s.responde("llama a taller")
        assertEquals("Llamando a Taller Prueba.", s.antes("sí", sinPc = false)!!.texto)
        assertNull(s.antes("pausa", sinPc = false))           // con la PC viva, lo de siempre va a ella
        assertFalse(tel.log.contains("pause"))
    }

    @Test fun conVariosContactosONingunoNoAdivina() {
        assertTrue(s.responde("llama a rosa")!!.texto.contains("Rosa Pérez, Rosa López"))
        assertNull(s.antes("sí", true))
        assertTrue(s.responde("llama a Pedro")!!.texto.startsWith("No encontré a «pedro»"))
        tel.contactos = null; assertFalse(s.responde("llama a rosa")!!.ok)
        assertEquals("¿Llamo a 55 1234 5678?", s.responde("marca al 55 1234 5678")!!.texto)
        assertFalse(tel.log.any { it.startsWith("llama") })
    }

    @Test fun diceLoQueDeVerdadPaso() {
        tel.llamo = false to "Android no me dejó iniciar la llamada"; s.responde("llama a taller")
        assertEquals(SinPc.Respuesta("No pude llamar: Android no me dejó iniciar la llamada.", false), s.antes("sí", true))
        tel.llamo = true to "ok, abrí el marcador: toca llamar|nombre=Taller Prueba"; s.responde("llama a taller")
        assertEquals("Abrí el marcador: toca llamar.", s.antes("sí", true)!!.texto)
        tel.musica = true to "ok|sonando=Uno — Los Prueba"
        assertEquals("Suena Uno, de Los Prueba.", s.responde("pon música")!!.texto); assertEquals("Ahora suena Uno, de Los Prueba.", s.responde("siguiente")!!.texto)
        tel.musica = true to "ok, no había nada sonando"; assertEquals("No había nada sonando.", s.responde("pausa")!!.texto)
        tel.musica = false to "abrí Spotify, pero no empezó a sonar"; assertEquals(SinPc.Respuesta("No pude: abrí Spotify, pero no empezó a sonar.", false), s.responde("pon música"))
        tel.volumen = false; assertEquals("Ya está al máximo.", s.responde("súbele")!!.texto)
        tel.volumen = null; assertFalse(s.responde("bájale")!!.ok)
    }

    @Test fun laHoraLaLinternaYLaAyuda() {
        assertEquals("Son las 3:05 de la tarde.", s.responde("¿Qué hora es?")!!.texto)
        assertEquals("Es la 1 de la madrugada.", SinPc.dice(LocalTime.of(1, 0))); assertEquals("Son las 12:30 de la tarde.", SinPc.dice(LocalTime.of(12, 30))); assertEquals("Son las 12 de la madrugada.", SinPc.dice(LocalTime.of(0, 0)))
        s.responde("prende la linterna"); s.responde("apaga la linterna"); assertEquals(listOf("linterna:true", "linterna:false"), tel.log)
        for (t in listOf("¿Qué puedes hacer sin la PC?", "qué puedes hacer sin internet", "qué puedes hacer")) assertTrue(t, s.responde(t)!!.texto.contains("llamar a un contacto"))
    }

    @Test fun lasNotasVanALaFilaYDiceQueNoSuenan() {
        assertEquals("Lo dejé en tus notas: «Comprar tornillos M4».", s.responde("Aurora, anota comprar tornillos M4.")!!.texto)
        val r = s.responde("recuérdame que mañana a las 5 llamé al Señor Ñúñez")!!
        assertTrue(r.texto, r.texto.contains("No va a sonar"))
        assertEquals(listOf("nota:Comprar tornillos M4", "tarea:Mañana a las 5 llamé al Señor Ñúñez"), tel.log)
        assertNull(s.responde("anota"))
    }

    @Test fun sabeSiLaPcContestaSinEsperarla() {
        var t = -5_000L; val v = PcViva { t }
        assertFalse(v.caida); v.noLlego(); assertTrue(v.caida)
        v.contesto(); assertFalse(v.caida)
        v.noLlego(); t += 90_001; assertFalse(v.caida)   // hace mucho: mejor preguntarle
    }

    @Test fun loQueSiLlegoNoSeRepiteAqui() {
        assertTrue(PcViva.noSalio(false, RuntimeException())); assertTrue(PcViva.noSalio(true, ConnectException("refused"))); assertTrue(PcViva.noSalio(true, UnknownHostException()))
        assertTrue(PcViva.noSalio(true, SocketTimeoutException("failed to connect to /100.1.1.1 after 5000ms")))
        assertFalse(PcViva.noSalio(true, SocketTimeoutException("Read timed out"))); assertFalse(PcViva.noSalio(true, SocketTimeoutException()))
    }
}
