package com.aurora

/** Lo que [PinGuardian] necesita del teléfono. El de verdad es [PinTelefono]; en las pruebas, uno falso que falla en cada paso. */
interface TelefonoPin {
    fun ahora(): Long
    fun espera(ms: Long)
    /** Está puesta la pantalla de bloqueo. */
    fun bloqueado(): Boolean
    /** Y además pide el PIN (con Smart Lock puede bastar con quitar el velo). */
    fun pidePin(): Boolean
    /** Las teclas le llegan a la pantalla de bloqueo, no a una app. */
    fun pinAlFrente(): Boolean
    /** Un aviso fuera de Aurora que apaga la pantalla en un rato, por si Aurora se cierra a medias. false: no quedó puesto. */
    fun centinela(poner: Boolean): Boolean
    fun despierta(): Boolean
    fun quitaVelo(): Boolean
    /** Apunta en disco que el PIN está por escribirse. false: no se pudo apuntar. */
    fun apuntaIntento(si: Boolean): Boolean
    fun escribePin(): Boolean
    fun enter(): Boolean
    /** Apaga la pantalla, que la bloquea. */
    fun duerme(): Boolean
    fun foto(): PinDecide.Foto
    /** Corre [f] aparte; null si no acabó en [ms]. */
    fun conLimite(ms: Long, f: () -> Pair<Boolean, String>): Pair<Boolean, String>?
    /** Apaga la función, borra el PIN y avisa con una notificación. */
    fun apagaFuncion(porque: String)
}

/**
 * 0.35: desbloquea, hace una orden y vuelve a bloquear. Lo que garantiza, pase lo que pase en medio:
 *  1. Si empezó a abrir, siempre vuelve a bloquear (y si no lo logra, lo dice, avisa y apaga la función).
 *  2. El PIN se escribe una vez como mucho, y solo con la pantalla de bloqueo al frente: nunca en una app.
 *  3. Si se escribió y no abrió, la función se apaga y el PIN se borra: con varios intentos malos Android bloquea el teléfono.
 *  4. Abierto, a lo mucho [LIMITE] ms.
 * Sin Android: se prueba con un teléfono falso. Se le llama solo si [PinDecide] dijo que sí.
 */
class PinGuardian(private val t: TelefonoPin) {
    companion object {
        const val LIMITE = 20_000L
        const val CENTINELA_S = 35    // más que LIMITE y lo que tarda en abrir
        const val NO_CERRO = "no pude volver a bloquear la pantalla: bloquéala tú"
    }

    private var tecleado = false      // se escribió el PIN (o eso se intentó) y aún no se ve que abriera

    fun haz(orden: String, hacer: () -> Pair<Boolean, String>): Pair<Boolean, String> {
        if (!intenta { t.centinela(true) }) {
            intenta { t.centinela(false) }
            return false to "no desbloqueé: Shizuku no contestó"
        }
        var r: Pair<Boolean, String> = false to "algo falló al desbloquear"
        var cerro = false
        try {
            val no = abre()
            r = if (no != null) false to no else ejecuta(orden, hacer)
        } catch (e: Exception) {
            r = false to "algo falló a medio camino (${e.javaClass.simpleName})"   // nunca el mensaje: podría traer de más
        } finally {
            cerro = cierra()
            if (tecleado) runCatching { t.apagaFuncion("Escribí tu PIN una vez y el teléfono no abrió. No lo intento otra vez: borré el PIN y apagué el desbloqueo con audífonos.") }
        }
        if (cerro) return r
        return if (r.first) true to PinDecide.conNota(r.second, NO_CERRO) else false to "${r.second}; además, $NO_CERRO"
    }

    private fun intenta(f: () -> Boolean) = runCatching(f).getOrDefault(false)

    /** null si quedó abierto; si no, por qué. */
    private fun abre(): String? {
        if (!t.despierta()) return "no pude encender la pantalla"
        t.espera(400)
        if (!t.bloqueado()) return null
        if (!t.quitaVelo()) return "no pude llegar a la pantalla del PIN"
        val fin = t.ahora() + 2500
        while (!(t.pidePin() && t.pinAlFrente())) {
            if (!t.bloqueado()) return null
            if (t.ahora() >= fin) return "no vi la pantalla del PIN al frente, así que no lo escribí"
            t.espera(250)
        }
        t.espera(700)   // que termine de subir el teclado
        if (!t.bloqueado()) return null   // lo abrió él, con su huella o su cara
        if (!t.pidePin() || !t.pinAlFrente()) return "la pantalla del PIN se quitó del frente, así que no lo escribí"
        if (!t.apuntaIntento(true)) return "no pude apuntar el intento, así que no escribí el PIN"

        tecleado = true
        t.escribePin()   // aunque diga que no salió: quizá sí llegó, así que cuenta como el único intento
        t.espera(500)
        // con la confirmación automática de Android 14 ya abrió, y ese Enter caería en una app
        if (t.bloqueado() && t.pinAlFrente()) t.enter()
        val tope = t.ahora() + 3000
        while (t.bloqueado()) {
            if (t.ahora() >= tope) return "escribí el PIN una vez y no abrió; apagué el desbloqueo con audífonos"
            t.espera(200)
        }
        tecleado = false
        t.apuntaIntento(false)
        return null
    }

    private fun ejecuta(orden: String, hacer: () -> Pair<Boolean, String>): Pair<Boolean, String> {
        val limite = t.ahora() + LIMITE
        val antes = t.foto()
        val r = t.conLimite(LIMITE, hacer) ?: return false to "tardó demasiado y volví a bloquear sin saber si se hizo"
        if (!r.first) return r
        if (r.second.startsWith("ok,")) { t.espera(1500); return r }   // hecho a medias: ya dice qué faltó
        val desde = t.ahora()
        val tope = minOf(desde + PinDecide.tope(orden), limite)
        while (!PinDecide.hecho(orden, antes, t.foto(), t.ahora() - desde)) {
            if (t.ahora() >= tope) return false to PinDecide.sinVer(orden)
            t.espera(300)
        }
        return r
    }

    /** Bloquea y lo comprueba, hasta tres veces. El centinela solo se quita cuando ya se vio bloqueado. */
    private fun cierra(): Boolean {
        repeat(3) {
            intenta { t.duerme() }
            repeat(10) {
                if (intenta { t.bloqueado() }) { intenta { t.centinela(false) }; return true }
                runCatching { t.espera(200) }
            }
        }
        runCatching { t.apagaFuncion("Desbloqueé para hacer lo que pediste y no pude volver a bloquear. Bloquea tu teléfono. Apagué el desbloqueo con audífonos.") }
        return false
    }
}
