package com.aurora

import org.json.JSONArray
import org.json.JSONObject

/**
 * 0.35: poner, pausar y cambiar la música comprobando que de verdad pasó. Antes se le pedía a Spotify y se contestaba «ok» sin mirar;
 * ahora se mira su reproductor y, si no suena, se intenta de otra forma. Sin Android: quien toca el teléfono es [ReproductorMusica], y
 * las pruebas usan uno falso.
 */

/** El reproductor de una app en un instante. [carga]: está por sonar. [posicion]: milisegundos de la canción, o -1 si no se sabe. */
data class Sonido(val pkg: String, val suena: Boolean, val titulo: String = "", val artista: String = "", val posicion: Long = -1,
                  val carga: Boolean = false, val busca: Boolean = false)

/** Lo que se le puede pedir al teléfono. Cada pedido dice si se pudo hacer, no si funcionó: eso se ve después en [de]. */
interface ReproductorMusica {
    /** ¿Se pueden ver los reproductores? (acceso a notificaciones). Sin él solo se sabe si suena algo ([suenaAlgo]). */
    val acceso: Boolean
    fun de(pkg: String): Sonido?
    /** El que está sonando ahora, o null. */
    fun activo(): Sonido?
    fun suenaAlgo(): Boolean
    fun buscar(pkg: String, pedido: String): Boolean
    /** Abre la app con la búsqueda puesta. */
    fun abrir(app: MusicApps.App, pedido: String): Abrio
    /** play, pause, next o previous: a la sesión de [pkg] si está viva; si no, su botón. */
    fun boton(pkg: String?, accion: String): Boolean
    fun espera(ms: Long)
    /** Llegó otra orden de música: esta ya no debe tocar nada. */
    fun cancelada(): Boolean

    enum class Abrio { SI, SIN_BUSQUEDA, SIN_PERMISO, FALLO }
}

/** Lo que pasó y por dónde: [pasos] va a la bitácora. */
class ResultadoMusica(val ok: Boolean, val detalle: String, val pasos: List<String>) { val par get() = ok to detalle }

object Musica {
    private const val MIRA = 250L          // cada cuánto se mira
    const val TOPE = 14_000L               // lo más que puede tardar todo
    private val VACIAS = setOf("cancion", "canciones", "musica", "algo", "pon", "ponme", "una", "uno", "las", "los", "del", "que", "mis", "para", "por", "con",
                               "playlist", "lista", "album", "disco", "artista", "grupo", "banda", "favor", "buena", "cualquier", "cualquiera", "spotify", "youtube", "music")

    private val CORTAS = setOf("de", "la", "el", "un", "a", "me", "en", "lo", "y", "o", "mi", "tu", "su", "al", "se")

    private fun palabras(s: String) = Chats.plano(s).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    private fun importantes(s: String) = palabras(s).filter { it !in VACIAS && it !in CORTAS }

    /** «algo de música»: no pide nada en particular, cualquier canción sirve. */
    fun cualquiera(pedido: String) = importantes(pedido).isEmpty()

    /** ¿Lo que suena es lo que se pidió? Solo sirve para decir que sí: un «no» puede ser una lista o un género. */
    fun coincide(pedido: String, s: Sonido): Boolean {
        val quiere = importantes(pedido)
        val hay = palabras("${s.titulo} ${s.artista}").toSet()
        return quiere.isNotEmpty() && quiere.all { it in hay }
    }

    private fun limpio(t: String) = t.replace(Regex("[|\\s]+"), " ").trim()

    /** «Título — Artista», o "" si la app no lo dice. */
    fun nombre(s: Sonido?): String = if (s == null || s.titulo.isBlank()) "" else limpio(s.titulo) + if (s.artista.isBlank()) "" else " — " + limpio(s.artista)

    /** El acuse de «está sonando»: «ok|sonando=Título — Artista», o «ok» si no se sabe qué. */
    fun sonando(s: Sonido?): String = nombre(s).let { if (it.isEmpty()) "ok" else "ok|sonando=$it" }

    private fun otra(antes: Sonido?, s: Sonido) = antes == null || s.titulo != antes.titulo || s.artista != antes.artista
    /** La misma canción empezó de nuevo. */
    private fun desdeElPrincipio(antes: Sonido?, s: Sonido) = antes != null && antes.posicion > 4_000 && s.posicion in 0..(antes.posicion - 3_000)

    /** ¿Ya suena lo que se pidió, y no lo que había antes? */
    fun esLoPedido(pedido: String, antes: Sonido?, s: Sonido?): Boolean = s != null && s.suena &&
        (otra(antes, s) || desdeElPrincipio(antes, s) || coincide(pedido, s) || cualquiera(pedido))

    /** Los pasos de la escalera, con lo que se espera a que suene después de cada uno. */
    enum class Paso(val ms: Long, val nombre: String) { BUSCA(4_000, "buscar en su sesión"), ABRE(6_000, "abrir la app"), TOCA(2_500, "darle play") }

    /**
     * Qué sigue: pedirle la búsqueda a su sesión si está viva (sirve con la pantalla apagada y no tapa nada), abrir la app con la búsqueda, y
     * darle play. Si la sesión aparece apenas al abrirla, ahí se le pide la búsqueda antes de darle play. null: no queda más que decirlo.
     */
    fun siguiente(hechos: Set<Paso>, s: Sonido?): Paso? = when {
        Paso.BUSCA !in hechos && s?.busca == true -> Paso.BUSCA
        Paso.ABRE !in hechos -> Paso.ABRE
        Paso.TOCA !in hechos && s?.suena != true -> Paso.TOCA
        else -> null
    }

    const val OTRA_ORDEN = "pediste otra cosa de música antes de que empezara"
    const val SIN_PANTALLA = "Android no deja abrir la música con la pantalla apagada. Activa «Abrir apps con la pantalla apagada» en el panel de Aurora, o abre Aurora y vuelve a pedirlo"

    /** Pone [pedido] en [app] y no dice que suena hasta verlo. */
    fun pon(tel: ReproductorMusica, app: MusicApps.App, pedido: String): ResultadoMusica {
        val pasos = mutableListOf<String>()
        fun fin(ok: Boolean, d: String) = ResultadoMusica(ok, d, pasos)
        if (app.kind == MusicApps.Kind.YOUTUBE) return when (tel.abrir(app, pedido)) {
            // YouTube normal no reproduce por búsqueda de medios: solo se abren sus resultados
            ReproductorMusica.Abrio.SI -> { pasos += "abrir la búsqueda: listo"; fin(true, "ok, abrí la búsqueda en YouTube; toca el video") }
            ReproductorMusica.Abrio.SIN_BUSQUEDA -> { pasos += "abrir sin la búsqueda"; fin(true, "ok, abrí YouTube, pero no aceptó la búsqueda; busca «$pedido» ahí") }
            ReproductorMusica.Abrio.SIN_PERMISO -> { pasos += "abrir: Android no dejó"; fin(false, SIN_PANTALLA) }
            ReproductorMusica.Abrio.FALLO -> { pasos += "abrir: falló"; fin(false, "YouTube no respondió") }
        }
        if (!tel.acceso) return aCiegas(tel, app, pedido, pasos)
        var antes = tel.de(app.pkg)
        val vacia = antes == null   // su reproductor no existía: no se sabe qué canción tenía guardada
        val hechos = mutableSetOf<Paso>()
        var abrio: ReproductorMusica.Abrio? = null
        var total = 0L
        while (total < TOPE) {
            if (tel.cancelada()) return fin(false, OTRA_ORDEN)
            val paso = siguiente(hechos, tel.de(app.pkg)) ?: break
            hechos += paso
            val pudo = when (paso) {
                Paso.BUSCA -> tel.buscar(app.pkg, pedido)
                Paso.ABRE -> tel.abrir(app, pedido).also { abrio = it }.let { it == ReproductorMusica.Abrio.SI || it == ReproductorMusica.Abrio.SIN_BUSQUEDA }
                Paso.TOCA -> tel.boton(app.pkg, "play")
            }
            if (!pudo) { pasos += "${paso.nombre}: no se pudo"; continue }
            var ms = 0L
            var seguidas = 0
            while (total < TOPE) {
                tel.espera(MIRA); ms += MIRA; total += MIRA
                if (tel.cancelada()) return fin(false, OTRA_ORDEN)
                val s = tel.de(app.pkg)
                // darle play a un reproductor recién despertado puede sacar la canción de ayer: ahí solo cuenta si es claramente lo pedido
                val bien = if (paso == Paso.TOCA && antes == null) s != null && s.suena && (coincide(pedido, s) || cualquiera(pedido)) else esLoPedido(pedido, antes, s)
                seguidas = if (bien) seguidas + 1 else 0
                if (seguidas >= 2) { pasos += "${paso.nombre}: sonó en ${ms / 1000.0} s"; return fin(true, sonando(s)) }   // dos veces: no un brinco entre canciones
                if (ms >= paso.ms + (if (s?.carga == true) 2_500 else 0) && seguidas == 0) break
            }
            pasos += "${paso.nombre}: " + if (tel.de(app.pkg)?.suena == true) "suena otra cosa" else "no sonó"
            if (paso == Paso.TOCA && antes == null) antes = tel.de(app.pkg)
        }
        val s = tel.de(app.pkg)
        if (s?.suena == true && vacia) return fin(true, "ok, ${app.label} ya suena" + nombre(s).let { if (it.isEmpty()) "" else " con $it" } + ", pero no sé si es lo que pediste")
        val abierta = abrio == ReproductorMusica.Abrio.SI || abrio == ReproductorMusica.Abrio.SIN_BUSQUEDA
        val hice = when {
            abrio == ReproductorMusica.Abrio.SIN_BUSQUEDA -> "abrí ${app.label}, pero no aceptó la búsqueda y"
            abierta -> "abrí ${app.label}, pero"
            else -> "le pedí «$pedido» a ${app.label}, pero"
        }
        return fin(false, when {
            s?.suena == true -> "$hice sigue sonando lo de antes" + nombre(s).let { if (it.isEmpty()) "" else ": $it" }
            !abierta && Paso.BUSCA !in hechos && abrio == ReproductorMusica.Abrio.SIN_PERMISO -> SIN_PANTALLA
            !abierta && Paso.BUSCA !in hechos -> "${app.label} no respondió"
            else -> "$hice no empezó a sonar"
        })
    }

    /** Sin acceso a notificaciones no se ve qué suena en cada app: se abre la búsqueda y se dice solo lo que se puede saber. */
    private fun aCiegas(tel: ReproductorMusica, app: MusicApps.App, pedido: String, pasos: MutableList<String>): ResultadoMusica {
        fun fin(ok: Boolean, d: String) = ResultadoMusica(ok, d, pasos)
        pasos += "sin acceso a notificaciones"
        val sonaba = tel.suenaAlgo()
        when (tel.abrir(app, pedido)) {
            ReproductorMusica.Abrio.SIN_PERMISO -> { pasos += "abrir la app: Android no dejó"; return fin(false, SIN_PANTALLA) }
            ReproductorMusica.Abrio.FALLO -> { pasos += "abrir la app: falló"; return fin(false, "${app.label} no respondió") }
            else -> {}
        }
        if (sonaba) { pasos += "abrir la app: ya sonaba algo"; return fin(true, "ok, abrí la búsqueda en ${app.label}, pero sin acceso a notificaciones no puedo ver si cambió la canción") }
        for (paso in listOf(Paso.ABRE, Paso.TOCA)) {
            if (tel.cancelada()) return fin(false, OTRA_ORDEN)
            if (paso == Paso.TOCA && !tel.boton(app.pkg, "play")) { pasos += "${paso.nombre}: no se pudo"; continue }
            if (hasta(tel, paso.ms) { tel.suenaAlgo() }) { pasos += "${paso.nombre}: suena algo"; return fin(true, "ok, abrí ${app.label} y ya suena algo, pero sin acceso a notificaciones no puedo ver qué") }
            if (tel.cancelada()) return fin(false, OTRA_ORDEN)
            pasos += "${paso.nombre}: no sonó"
        }
        return fin(false, "abrí ${app.label}, pero no empezó a sonar")
    }

    /** Mira cada [MIRA] hasta que [f] se cumpla dos veces seguidas. */
    private fun hasta(tel: ReproductorMusica, ms: Long, f: () -> Boolean): Boolean {
        var t = 0L; var seguidas = 0
        while (t < ms && !tel.cancelada()) { tel.espera(MIRA); t += MIRA; seguidas = if (f()) seguidas + 1 else 0; if (seguidas >= 2) return true }
        return false
    }

    /**
     * play, pause, next y previous. [ultima]: la última app de música que sonó. [enPausa]: Aurora detuvo la música para oírte
     * ([FocusAdapter]), así que aunque ahora no suene, seguirá sola al terminar si no se le dice nada.
     */
    fun boton(tel: ReproductorMusica, accion: String, ultima: String?, enPausa: Boolean = false): ResultadoMusica {
        val pasos = mutableListOf<String>()
        fun fin(ok: Boolean, d: String, p: String) = ResultadoMusica(ok, d, pasos.apply { add(p) })
        if (accion !in listOf("play", "pause", "next", "previous")) return fin(false, "acción desconocida", accion)
        if (accion == "play") return sigue(tel, ultima ?: SPOTIFY, pasos)
        if (!tel.acceso) return botonACiegas(tel, accion, enPausa, pasos)
        val s = tel.activo() ?: ultima?.let { tel.de(it) }
        if (accion == "pause") {
            if (s == null && enPausa) { tel.boton(null, "pause"); return fin(true, "ok", "pausa: ya estaba detenida para oírte") }
            if (s == null || (!s.suena && !s.carga && !enPausa)) return fin(true, "ok, no había nada sonando", "pausa: no sonaba nada")
            for (intento in 1..2) {
                tel.boton(s.pkg, "pause")
                if (hasta(tel, 1_500) { tel.de(s.pkg)?.suena != true }) return fin(true, "ok", "pausa: listo")
                if (tel.cancelada()) return fin(false, OTRA_ORDEN, "pausa: llegó otra orden")
            }
            return fin(false, "le pedí pausa a ${app(s.pkg)}, pero sigue sonando", "pausa: no hizo caso")
        }
        if (s == null) return fin(false, "no hay música abierta en el teléfono", "$accion: sin reproductor")
        val como = if (accion == "next") "la siguiente" else "la anterior"
        tel.boton(s.pkg, accion)
        fun cambio() = tel.de(s.pkg)?.let { n -> otra(s, n) || desdeElPrincipio(s, n) } == true
        if (!hasta(tel, 4_000) { cambio() }) return fin(false, if (tel.cancelada()) OTRA_ORDEN else "le pedí $como a ${app(s.pkg)}, pero no cambió la canción", "$accion: no cambió")
        // cambió: ¿suena? (con la música detenida para oírte, sonará en cuanto Aurora termine de hablar)
        val suena = enPausa || hasta(tel, 1_500) { tel.de(s.pkg)?.suena == true } || run { tel.boton(s.pkg, "play"); hasta(tel, 1_500) { tel.de(s.pkg)?.suena == true } }
        val n = tel.de(s.pkg)
        return if (suena) fin(true, sonando(n), "$accion: listo") else fin(true, "ok, cambié la canción" + nombre(n).let { if (it.isEmpty()) "" else " a $it" } + ", pero está en pausa", "$accion: cambió sin sonar")
    }

    /** «pon música» sin decir cuál: sigue lo último que estabas oyendo, en la app donde lo oías. */
    private fun sigue(tel: ReproductorMusica, pkg: String, pasos: MutableList<String>): ResultadoMusica {
        fun fin(ok: Boolean, d: String) = ResultadoMusica(ok, d, pasos)
        if (!tel.acceso) {
            if (tel.suenaAlgo()) { pasos += "play: ya sonaba algo"; return fin(true, "ok") }
            if (!tel.boton(pkg, "play")) { pasos += "play: sin app"; return fin(false, "no encontré una app de música en el teléfono") }
            val si = hasta(tel, 5_000) { tel.suenaAlgo() }
            pasos += "play sin acceso a notificaciones: " + if (si) "suena algo" else "no sonó"
            return if (si) fin(true, "ok") else fin(false, "le di play a ${app(pkg)}, pero no empezó a sonar")
        }
        tel.activo()?.let { pasos += "play: ya sonaba"; return fin(true, sonando(it)) }
        fun suena() = tel.de(pkg)?.suena == true
        if (tel.boton(pkg, "play")) {
            // con la sesión viva contesta enseguida; si hubo que despertar la app, tarda más
            if (hasta(tel, if (tel.de(pkg) != null) 3_000 else 5_000) { suena() }) { pasos += "play: sonó"; return fin(true, sonando(tel.de(pkg))) }
            pasos += "play: no sonó"
        } else pasos += "play: no se pudo"
        if (tel.cancelada()) return fin(false, OTRA_ORDEN)
        val app = MusicApps.ALL.firstOrNull { it.pkg == pkg } ?: return fin(false, "le di play a la app de música, pero no empezó a sonar")
        val a = tel.abrir(app, "")
        if (a == ReproductorMusica.Abrio.SIN_PERMISO) { pasos += "abrir: Android no dejó"; return fin(false, "le di play a ${app.label}, pero no empezó a sonar") }
        if (a == ReproductorMusica.Abrio.FALLO) { pasos += "abrir: falló"; return fin(false, "${app.label} no respondió") }
        if (!hasta(tel, 4_000) { tel.de(pkg) != null } || tel.cancelada()) { pasos += "abrir: sin reproductor"; return fin(false, if (tel.cancelada()) OTRA_ORDEN else "abrí ${app.label}, pero no empezó a sonar") }
        if (!suena()) tel.boton(pkg, "play")
        val si = hasta(tel, 3_000) { suena() }
        pasos += "abrir y play: " + if (si) "sonó" else "no sonó"
        return if (si) fin(true, sonando(tel.de(pkg))) else fin(false, "abrí ${app.label}, pero no empezó a sonar")
    }

    private fun botonACiegas(tel: ReproductorMusica, accion: String, enPausa: Boolean, pasos: MutableList<String>): ResultadoMusica {
        fun fin(ok: Boolean, d: String, p: String) = ResultadoMusica(ok, d, pasos.apply { add("$p (sin acceso a notificaciones)") })
        if (accion == "pause") {
            if (!tel.suenaAlgo() && !enPausa) return fin(true, "ok, no había nada sonando", "pausa: no sonaba nada")
            tel.boton(null, "pause")
            return if (hasta(tel, 2_500) { !tel.suenaAlgo() }) fin(true, "ok", "pausa: listo") else fin(false, "pedí pausa, pero sigue sonando", "pausa: no hizo caso")
        }
        if (!tel.suenaAlgo() && !enPausa) return fin(false, "no hay música sonando", "$accion: no sonaba nada")
        tel.boton(null, accion)
        return fin(true, "ok, pedí ${if (accion == "next") "la siguiente" else "la anterior"}, pero sin acceso a notificaciones no puedo ver si cambió", "$accion: sin comprobar")
    }

    const val SPOTIFY = "com.spotify.music"
    private fun app(pkg: String) = MusicApps.ALL.firstOrNull { it.pkg == pkg }?.label ?: "la app de música"

    /** ¿Se recuerda como «lo último que estaba oyendo»? Un video de YouTube o un audio de WhatsApp no son su música. */
    fun esDeMusica(pkg: String, deAudio: Boolean): Boolean = pkg != "com.google.android.youtube" && (MusicApps.ALL.any { it.pkg == pkg } || deAudio)
}

/**
 * Los últimos intentos de poner música, para ver qué falla en el teléfono de verdad: hora, app, pasos y si funcionó. No guarda lo que se
 * pidió ni qué canción sonó.
 */
class BitacoraMusica(guardado: String? = null) {
    data class Intento(val hora: String, val app: String, val pasos: List<String>, val ok: Boolean)

    private val l = ArrayDeque<Intento>()
    init {
        runCatching { JSONArray(guardado ?: "[]") }.getOrNull()?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { o ->
                l += Intento(o.optString("h"), o.optString("a"), o.optJSONArray("p")?.let { p -> List(p.length()) { p.optString(it) } }.orEmpty(), o.optBoolean("ok"))
            }
        }
    }

    @Synchronized fun agrega(i: Intento) { l += i; while (l.size > TOPE) l.removeFirst() }
    @Synchronized fun todos(): List<Intento> = l.toList()
    @Synchronized fun json(): String = JSONArray().also { a -> l.forEach { a.put(JSONObject().put("h", it.hora).put("a", it.app).put("p", JSONArray(it.pasos)).put("ok", it.ok)) } }.toString()

    /** Para copiarla, del más nuevo al más viejo. */
    fun texto(): String = todos().asReversed().joinToString("\n") { "${it.hora} · ${it.app} · ${if (it.ok) "bien" else "falló"} · ${it.pasos.joinToString(" → ")}" }

    /** La fila «Música» del panel. */
    fun fila(acceso: Boolean): Pair<String, String> {
        val u = todos().lastOrNull()
        return when {
            !acceso -> "warn" to "Sin acceso a notificaciones no puedo ver si de verdad suena"
            u == null -> "on" to "Comprueba que suene antes de decir que ya"
            u.ok -> "on" to "La última vez funcionó (${u.app}, ${u.hora})"
            else -> "warn" to "La última vez falló (${u.app}, ${u.hora}): ${u.pasos.lastOrNull().orEmpty()}"
        }
    }

    companion object { const val TOPE = 30 }
}
