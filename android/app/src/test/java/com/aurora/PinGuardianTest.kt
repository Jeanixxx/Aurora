package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.35: pase lo que pase, se vuelve a bloquear; el PIN se escribe una vez como mucho y nunca en una app. */
class PinGuardianTest {
    private enum class Falla { NO, FALSO, TRUENA }

    /** Un teléfono de mentira. [falla]: qué paso sale mal y cómo; [desde]: a partir de qué vez. */
    private class Falso(val falla: Map<String, Falla> = emptyMap(), val desde: Int = 1, val pinBueno: Boolean = true, val soloEnter: Boolean = true) : TelefonoPin {
        var reloj = 0L; var candado = true; var veloArriba = false
        var frente: String = "NotificationShade"   // quién recibe las teclas
        var tecleadoEn = mutableListOf<String>(); var enters = mutableListOf<String>()
        var centinela = false; var intento = false; var apagada: String? = null
        var abiertoDesde = -1L; var masAbierto = 0L
        var alFinal = PinDecide.Foto(enApp = true, suena = true, llamada = true)
        val veces = HashMap<String, Int>()
        var pideTambien = true

        private fun paso(n: String, bien: () -> Unit): Boolean {
            val v = veces.merge(n, 1, Int::plus)!!
            when (if (v >= desde) falla[n] ?: Falla.NO else Falla.NO) { Falla.TRUENA -> throw IllegalStateException("secreto 4821"); Falla.FALSO -> return false; Falla.NO -> { bien(); return true } }
        }
        private fun abre() { candado = false; frente = "com.app/.Principal"; abiertoDesde = reloj }

        override fun ahora() = reloj
        override fun espera(ms: Long) { reloj += ms; paso("espera") {} }
        override fun bloqueado(): Boolean { paso("bloqueado") {}; return candado }
        override fun pidePin() = paso("pidePin") {} && candado && pideTambien
        var tapaAlSegundoVistazo = false   // p. ej. entra una llamada mientras sube el teclado del PIN
        override fun pinAlFrente() = paso("pinAlFrente") { if (tapaAlSegundoVistazo && veces["pinAlFrente"] == 2) frente = "com.telefono/.Llamada" } && frente == "NotificationShade" && veloArriba
        override fun centinela(poner: Boolean) = paso(if (poner) "centinela" else "quitaCentinela") { centinela = poner }
        override fun despierta() = paso("despierta") {}
        override fun quitaVelo() = paso("quitaVelo") { veloArriba = true; if (!pideTambien) abre() }
        override fun apuntaIntento(si: Boolean) = paso("apuntaIntento") { intento = si }
        override fun escribePin() = paso("escribePin") { tecleadoEn.add(frente); if (pinBueno && !soloEnter) abre() }
        override fun enter() = paso("enter") { enters.add(frente); if (pinBueno && tecleadoEn.isNotEmpty()) abre() }
        override fun duerme() = paso("duerme") { if (!candado) masAbierto = maxOf(masAbierto, reloj - abiertoDesde); candado = true; veloArriba = false; frente = "NotificationShade" }
        override fun foto(): PinDecide.Foto { paso("foto") {}; return if (hecho) alFinal else PinDecide.Foto() }
        var hecho = false; var tarda = 0L
        override fun conLimite(ms: Long, f: () -> Pair<Boolean, String>): Pair<Boolean, String>? {
            paso("conLimite") {}
            if (tarda > ms) { reloj += ms; return null }
            reloj += tarda; return f().also { hecho = true }
        }
        override fun apagaFuncion(porque: String) { apagada = porque; paso("apagaFuncion") {} }
    }

    private fun corre(t: Falso, orden: String = "music", hacer: () -> Pair<Boolean, String> = { true to "ok" }) = PinGuardian(t).haz(orden, hacer)

    @Test fun abreHaceYVuelveABloquear() {
        for (orden in PinDecide.ORDENES) for (soloEnter in listOf(true, false)) {
            val t = Falso(soloEnter = soloEnter); var hechas = 0
            assertEquals(true to "ok|nombre=Ana", corre(t, orden) { assertFalse("ya debía estar abierto", t.candado); hechas++; true to "ok|nombre=Ana" })
            assertEquals(1, hechas); assertTrue(t.candado); assertFalse(t.centinela); assertFalse(t.intento); assertEquals(null, t.apagada)
            assertEquals(listOf("NotificationShade"), t.tecleadoEn)
            assertEquals("si ya abrió solo, el Enter caería en una app", if (soloEnter) listOf("NotificationShade") else emptyList<String>(), t.enters)
            assertTrue("$orden: ${t.masAbierto} ms", t.masAbierto <= PinGuardian.LIMITE)
        }
    }

    private val pasos = listOf("espera", "bloqueado", "pidePin", "pinAlFrente", "centinela", "quitaCentinela", "despierta", "quitaVelo", "apuntaIntento", "escribePin", "enter", "foto", "conLimite")

    @Test fun conCualquierPasoFallandoQuedaBloqueadoYSinRepetirElPin() {
        for (n in pasos) for (como in listOf(Falla.FALSO, Falla.TRUENA)) for (desde in 1..8) for (bueno in listOf(true, false)) {
            val t = Falso(mapOf(n to como), desde, bueno); val caso = "$n $como desde $desde, pin bueno $bueno"
            val (_, dicho) = corre(t)
            assertTrue(caso, t.candado)
            assertTrue(caso, t.tecleadoEn.size <= 1 && t.enters.size <= 1)
            assertTrue(caso, (t.tecleadoEn + t.enters).all { it == "NotificationShade" })
            assertFalse(caso, dicho.contains("4821"))
            // se tecleó y no se vio abrir: o la función se apagó, o quedó apuntado para apagarla la próxima vez
            if (t.tecleadoEn.isNotEmpty() && !bueno) assertTrue(caso, t.apagada != null)
        }
    }

    @Test fun siLaOrdenFallaOTruenaTambienBloquea() {
        Falso().let { t -> assertEquals(false to "no_instalada", corre(t) { false to "no_instalada" }); assertTrue(t.candado); assertEquals(null, t.apagada) }
        Falso().let { t -> assertFalse(corre(t) { throw IllegalArgumentException("x") }.first); assertTrue(t.candado) }
        Falso().let { t -> t.tarda = 60_000; assertFalse(corre(t).first); assertTrue(t.candado); assertTrue(t.masAbierto in 20_000..21_000) }
    }

    @Test fun siNoSeVeQueSeHizoLoDiceYBloqueaATiempo() {
        for (orden in PinDecide.ORDENES) for (tarda in listOf(0L, 13_000L, 19_900L)) {
            val t = Falso().apply { alFinal = PinDecide.Foto(); this.tarda = tarda }
            val (ok, dicho) = corre(t, orden)
            assertFalse(ok); assertTrue(dicho, dicho.contains("no alcancé a ver")); assertTrue(t.candado)
            assertTrue("$orden ${t.masAbierto}", t.masAbierto <= PinGuardian.LIMITE + 1000)
        }
    }

    @Test fun conElPinMaloUnSoloIntentoSeApagaYAvisa() {
        val t = Falso(pinBueno = false); var hechas = 0
        assertFalse(corre(t) { hechas++; true to "ok" }.first)
        assertEquals(0, hechas); assertEquals(1, t.tecleadoEn.size); assertTrue(t.apagada!!.contains("una vez")); assertTrue(t.candado)
        assertTrue("queda apuntado aunque Aurora se cerrara", t.intento)
    }

    @Test fun siNoHayPantallaDelPinAlFrenteNoSeEscribe() {
        val t = Falso().apply { frente = "com.banco/.Entrar" }
        assertFalse(corre(t).first); assertTrue(t.tecleadoEn.isEmpty()); assertEquals(null, t.apagada); assertTrue(t.candado)
    }

    @Test fun siAlgoSePoneEncimaJustoAntesNoSeEscribe() {
        val t = Falso().apply { tapaAlSegundoVistazo = true }
        assertFalse(corre(t).first); assertTrue(t.tecleadoEn.isEmpty()); assertFalse(t.intento); assertEquals(null, t.apagada); assertTrue(t.candado)
    }

    @Test fun siBastaQuitarElVeloNoSeEscribeElPin() {
        val t = Falso().apply { pideTambien = false }
        assertTrue(corre(t).first); assertTrue(t.tecleadoEn.isEmpty()); assertTrue(t.candado)
    }

    @Test fun siNoLograBloquearLoDiceYDejaElCentinela() {
        val t = Falso(mapOf("duerme" to Falla.FALSO))
        val (ok, dicho) = corre(t)
        assertTrue(ok); assertEquals("ok, " + PinGuardian.NO_CERRO, dicho)
        assertTrue("el centinela sigue puesto y apaga la pantalla después", t.centinela); assertTrue(t.apagada!!.contains("Bloquea tu teléfono"))
        assertEquals(3, t.veces["duerme"])
        // a la tercera sí
        Falso(mapOf("duerme" to Falla.TRUENA)).let { assertFalse(PinGuardian(it).haz("music") { false to "no" }.second.isEmpty()) }
    }

    @Test fun sinCentinelaNoSeAbre() {
        val t = Falso(mapOf("centinela" to Falla.FALSO)); var hechas = 0
        assertFalse(corre(t) { hechas++; true to "ok" }.first)
        assertEquals(0, hechas); assertEquals(null, t.veces["despierta"]); assertTrue(t.tecleadoEn.isEmpty())
    }

    @Test fun elCentinelaDaTiempoDeSobra() = assertTrue(PinGuardian.CENTINELA_S * 1000L > PinGuardian.LIMITE + 10_000)
}
