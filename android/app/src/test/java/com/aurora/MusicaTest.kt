package com.aurora

import com.aurora.ReproductorMusica.Abrio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.35: Aurora solo dice que la música suena si el reproductor lo confirma. */
class MusicaTest {
    /** Un teléfono de mentira: [al] dice qué pasa con cada pedido, y [en] lo que cambia tantos milisegundos después. */
    private class Tel(override val acceso: Boolean = true, val puede: Abrio = Abrio.SI, val al: Tel.(String) -> Unit = {}) : ReproductorMusica {
        var ahora = 0L
        var s: Sonido? = null
        var ruido = false           // lo que ve AudioManager.isMusicActive
        var cancelaEn = Long.MAX_VALUE
        var hayBoton = true
        val pedidos = mutableListOf<String>()
        private val luego = mutableListOf<Pair<Long, () -> Unit>>()
        fun en(ms: Long, f: () -> Unit) { luego += (ahora + ms) to f }
        private fun pide(q: String) { pedidos += q; al(q) }
        override fun de(pkg: String) = s?.takeIf { it.pkg == pkg }
        override fun activo() = s?.takeIf { it.suena }
        override fun suenaAlgo() = ruido
        override fun buscar(pkg: String, pedido: String): Boolean { pide("busca"); return true }
        override fun abrir(app: MusicApps.App, pedido: String): Abrio { if (puede == Abrio.SI || puede == Abrio.SIN_BUSQUEDA) pide("abre"); return puede }
        override fun boton(pkg: String?, accion: String): Boolean { if (hayBoton) pide(accion); return hayBoton }
        override fun espera(ms: Long) { ahora += ms; luego.filter { it.first <= ahora }.also { luego.removeAll(it) }.forEach { it.second() } }
        override fun cancelada() = ahora >= cancelaEn
    }

    private val spotify = MusicApps.byId("spotify")!!
    private fun cancion(t: String, a: String = "Los Prueba", suena: Boolean = true, pos: Long = 0, busca: Boolean = true) = Sonido(spotify.pkg, suena, t, a, pos, busca = busca)
    private fun pon(t: Tel, q: String = "la bamba") = Musica.pon(t, spotify, q)

    // ---------------------------------------------------------------- poner

    @Test fun suenaALaPrimeraConLaSesionVivaYNoAbreNada() {
        val t = Tel { if (it == "busca") en(800) { s = cancion("La Bamba", "Ritchie") } }
        t.s = cancion("Otra", suena = false)
        val r = pon(t)
        assertEquals(true to "ok|sonando=La Bamba — Ritchie", r.par)
        assertEquals(listOf("busca"), t.pedidos)
        assertTrue(t.ahora < 1500)
    }

    @Test fun sinSesionAbreLaAppYCompruebaQueSuena() {
        val t = Tel { if (it == "abre") en(3000) { s = cancion("La Bamba") } }
        assertEquals(true to "ok|sonando=La Bamba — Los Prueba", pon(t).par)
        assertEquals(listOf("abre"), t.pedidos)
    }

    @Test fun siSoloSeAbreLePideLaBusquedaASuSesionRecienNacida() {   // lo que le pasaba a Spotify: se abre y no suena
        val t = Tel { if (it == "abre") en(1000) { s = cancion("La Bamba", suena = false) }; if (it == "busca") en(500) { s = cancion("La Bamba") } }
        assertTrue(pon(t).ok)
        assertEquals(listOf("abre", "busca"), t.pedidos)
    }

    @Test fun siCargaPeroNoArrancaLeDaPlay() {
        val t = Tel { if (it == "abre") en(1000) { s = cancion("La Bamba", suena = false, busca = false) }; if (it == "play") s = cancion("La Bamba") }
        assertEquals("ok|sonando=La Bamba — Los Prueba", pon(t).detalle)
        assertEquals(listOf("abre", "play"), t.pedidos)
    }

    @Test fun siNuncaSuenaLoDiceYNoTardaMasDeQuinceSegundos() {
        for (sesion in listOf(null, cancion("Vieja", suena = false))) {
            val t = Tel(); t.s = sesion
            val r = pon(t)
            assertEquals(false to "abrí Spotify, pero no empezó a sonar", r.par)
            assertTrue("${t.ahora}", t.ahora <= 15_000)
            assertTrue(r.pasos.size >= 2)
        }
    }

    @Test fun laCancionQueYaSonabaNoCuentaComoExito() {
        val t = Tel(); t.s = cancion("La de antes", pos = 60_000)
        val r = pon(t)
        assertFalse(r.ok)
        assertEquals("abrí Spotify, pero sigue sonando lo de antes: La de antes — Los Prueba", r.detalle)
        assertFalse(t.pedidos.contains("play"))   // ya suena: darle play no arregla nada
    }

    @Test fun siElPlaySoloReviveLaCancionViejaTampoco() {
        val t = Tel { if (it == "play") s = cancion("La de antes") }
        t.s = cancion("La de antes", suena = false)
        assertFalse(pon(t).ok)
    }

    @Test fun laMismaCancionDesdeElPrincipioOPedidaPorSuNombreSiCuenta() {
        val desde = Tel { if (it == "busca") s = cancion("X", pos = 0) }; desde.s = cancion("X", pos = 90_000)
        assertTrue(pon(desde, "rock de los ochenta").ok)
        val nombre = Tel(); nombre.s = cancion("La Bamba", pos = 50)
        assertTrue(pon(nombre).ok)
    }

    @Test fun unBrincoDeUnInstanteNoEsSonar() {
        val t = Tel { if (it == "busca") { en(250) { s = cancion("Nueva") }; en(500) { s = cancion("Nueva", suena = false) } } }
        t.s = cancion("Vieja", suena = false)
        assertFalse(pon(t).ok)
    }

    @Test fun conLaPantallaApagadaYSinPermisoDespiertaLaAppYLePideLaBusqueda() {
        val t = Tel(puede = Abrio.SIN_PERMISO) { if (it == "play") en(500) { s = cancion("La de ayer") }; if (it == "busca") en(500) { s = cancion("La Bamba") } }
        assertEquals("ok|sonando=La Bamba — Los Prueba", pon(t).detalle)
        val nada = Tel(puede = Abrio.SIN_PERMISO); nada.hayBoton = false
        assertEquals(false to Musica.SIN_PANTALLA, pon(nada).par)
    }

    @Test fun siDespertoConAlgoDesconocidoNoAseguraQueEsLoPedido() {
        val t = Tel { if (it == "play") s = cancion("Quién sabe", busca = false) }
        val r = pon(t)
        assertTrue(r.detalle, r.ok && r.detalle.startsWith("ok, Spotify ya suena con Quién sabe") && r.detalle.contains("no sé si es lo que pediste"))
    }

    @Test fun sinMetadatosSoloDiceOk() {
        val t = Tel { if (it == "abre") s = cancion("", "") }
        assertEquals(true to "ok", pon(t).par)
    }

    @Test fun sinAccesoANotificacionesDiceSoloLoQueSabe() {
        val suena = Tel(acceso = false) { if (it == "abre") en(1000) { ruido = true } }
        val r = pon(suena)
        assertTrue(r.detalle, r.ok && r.detalle.startsWith("ok, ") && r.detalle.contains("sin acceso a notificaciones"))
        assertEquals(false to "abrí Spotify, pero no empezó a sonar", pon(Tel(acceso = false)).par)
        val sonaba = Tel(acceso = false); sonaba.ruido = true
        assertTrue(pon(sonaba).detalle.contains("no puedo ver si cambió"))
    }

    @Test fun youtubeSoloAbreLaBusqueda() {
        assertEquals(true to "ok, abrí la búsqueda en YouTube; toca el video", Musica.pon(Tel(), MusicApps.byId("youtube")!!, "x").par)
    }

    @Test fun otraOrdenLaCancelaSinTocarNadaMas() {
        val t = Tel(); t.cancelaEn = 1000
        assertEquals(false to Musica.OTRA_ORDEN, pon(t).par)
        assertEquals(listOf("abre"), t.pedidos)
    }

    @Test fun elNombreNoRompeElAcuse() = assertEquals("ok|sonando=A B — C", Musica.sonando(cancion("A | B\n", " C")))

    @Test fun loGenericoAceptaCualquierCancion() {
        assertTrue(Musica.cualquiera("algo de música")); assertFalse(Musica.cualquiera("música de Queen")); assertFalse(Musica.cualquiera("U2"))
        val t = Tel { if (it == "busca") s = cancion("La de antes") }; t.s = cancion("La de antes", suena = false)
        assertTrue(pon(t, "algo de música").ok)
    }

    // ---------------------------------------------------------------- play, pause, next y previous

    private fun boton(t: Tel, a: String, ultima: String? = spotify.pkg, enPausa: Boolean = false) = Musica.boton(t, a, ultima, enPausa).par

    @Test fun ponMusicaSigueLoUltimoYLoComprueba() {
        val viva = Tel { if (it == "play") en(500) { s = cancion("La de antes") } }; viva.s = cancion("La de antes", suena = false)
        assertEquals(true to "ok|sonando=La de antes — Los Prueba", boton(viva, "play"))
        val dormida = Tel { if (it == "play") en(3000) { s = cancion("La de ayer") } }
        assertEquals("ok|sonando=La de ayer — Los Prueba", boton(dormida, "play", ultima = null).second)   // sin saber cuál fue, Spotify
        val otra = Tel { if (it == "play") s = Sonido("app.podcast", true, "Capítulo 3") }
        assertEquals(true to "ok|sonando=Capítulo 3", boton(otra, "play", ultima = "app.podcast"))
        val sorda = Tel()
        assertEquals(false to "abrí Spotify, pero no empezó a sonar", boton(sorda, "play")); assertTrue(sorda.ahora <= 15_000)
        val ya = Tel(); ya.s = cancion("X")
        assertEquals("ok|sonando=X — Los Prueba", boton(ya, "play").second); assertTrue(ya.pedidos.isEmpty())
    }

    @Test fun siElPlayNoBastaAbreLaAppYLeDaPlay() {
        var abierta = false
        val t = Tel { if (it == "abre") { abierta = true; en(1000) { s = cancion("X", suena = false) } }; if (it == "play" && abierta) s = cancion("X") }
        assertTrue(boton(t, "play").first)
        assertEquals(listOf("play", "abre", "play"), t.pedidos)
    }

    @Test fun pausaDiceLaVerdad() {
        val bien = Tel { if (it == "pause") en(250) { s = s!!.copy(suena = false) } }; bien.s = cancion("X")
        assertEquals(true to "ok", boton(bien, "pause"))
        val terca = Tel(); terca.s = cancion("X")
        assertEquals(false to "le pedí pausa a Spotify, pero sigue sonando", boton(terca, "pause"))
        assertEquals(true to "ok, no había nada sonando", boton(Tel(), "pause"))
    }

    @Test fun pausaMientrasAuroraLaTeniaDetenidaSiSeManda() {   // si no, la música seguiría sola al terminar de hablar
        val t = Tel(); t.s = cancion("X", suena = false)
        assertEquals(true to "ok", boton(t, "pause", enPausa = true))
        assertEquals(listOf("pause"), t.pedidos)
    }

    @Test fun siguienteDiceQueSuenaAhora() {
        val t = Tel { if (it == "next") en(500) { s = cancion("Dos") } }; t.s = cancion("Uno")
        assertEquals(true to "ok|sonando=Dos — Los Prueba", boton(t, "next"))
        val nada = Tel(); nada.s = cancion("Uno")
        assertEquals(false to "le pedí la siguiente a Spotify, pero no cambió la canción", boton(nada, "next"))
        assertEquals(false to "no hay música abierta en el teléfono", boton(Tel(), "next"))
        val callada = Tel { if (it == "next") s = cancion("Dos", suena = false) }; callada.s = cancion("Uno", suena = false)
        assertEquals(true to "ok, cambié la canción a Dos — Los Prueba, pero está en pausa", boton(callada, "next"))
    }

    @Test fun laAnteriorTambienCuentaSiEmpiezaDeNuevo() {
        val t = Tel { if (it == "previous") s = cancion("Uno", pos = 100) }; t.s = cancion("Uno", pos = 70_000)
        assertTrue(boton(t, "previous").first)
    }

    @Test fun soloSeRecuerdaLoQueEsMusica() {
        assertTrue(Musica.esDeMusica("com.spotify.music", false)); assertTrue(Musica.esDeMusica("app.podcast", true))
        assertFalse(Musica.esDeMusica("com.google.android.youtube", true)); assertFalse(Musica.esDeMusica("com.whatsapp", false))
    }

    // ---------------------------------------------------------------- la bitácora

    @Test fun laBitacoraGuardaTreintaYNoDiceQueSePidio() {
        val b = BitacoraMusica()
        val r = pon(Tel { if (it == "abre") s = cancion("Canción Secreta") }, "algo muy personal")
        repeat(40) { b.agrega(BitacoraMusica.Intento("30/12 10:$it", "Spotify", r.pasos, it != 39)) }
        val leida = BitacoraMusica(b.json())
        assertEquals(30, leida.todos().size)
        assertTrue(leida.texto().lines().first().startsWith("30/12 10:39 · Spotify · falló · abrir la app: sonó en"))
        assertFalse(leida.texto().contains("Secreta") || leida.texto().contains("personal"))
        assertEquals("warn", leida.fila(true).first); assertEquals("warn", BitacoraMusica().fila(false).first); assertEquals("on", BitacoraMusica("basura").fila(true).first)
        assertNotNull(leida.json())
    }
}
