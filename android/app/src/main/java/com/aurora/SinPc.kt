package com.aurora

import java.time.LocalTime

/**
 * 0.35: lo que Aurora entiende y hace ella sola cuando la PC no contesta: la música, el volumen, llamar, la linterna, la hora y dejar una
 * nota. Frases completas y conocidas, sin adivinar: lo que no entiende sigue su camino de siempre. Sin Android: el teléfono es [Manos].
 */
class SinPc(private val manos: Manos, private val hora: () -> LocalTime = LocalTime::now, private val reloj: () -> Long = System::currentTimeMillis) {
    interface Manos {
        /** play, pause, next o previous, ya comprobado ([Musica.boton]). */
        fun musica(accion: String): Pair<Boolean, String>
        /** true: cambió; false: ya estaba al tope; null: Android no dejó. */
        fun volumen(subir: Boolean): Boolean?
        fun linterna(prende: Boolean): Boolean
        /** El contacto, o null si falta el permiso. */
        fun contacto(quien: String): ContactMatch.Result?
        fun llama(quien: String): Pair<Boolean, String>
        /** Deja la nota ([tarea] false) o el pendiente sin hora (true) en la fila que se manda al volver la PC. */
        fun anota(texto: String, tarea: Boolean): Boolean
    }

    /** [pregunta]: espera un sí o un no. */
    data class Respuesta(val texto: String, val ok: Boolean = true, val pregunta: Boolean = false)

    sealed class Orden {
        data class Media(val accion: String) : Orden()
        data class Volumen(val subir: Boolean) : Orden()
        data class Linterna(val prende: Boolean) : Orden()
        data class Llama(val quien: String) : Orden()
        data class Anota(val texto: String, val tarea: Boolean) : Orden()
        object Hora : Orden()
        object Ayuda : Orden()
    }

    private class Llamada(val nombre: String, val hasta: Long, val repetida: Boolean = false)
    private var llamada: Llamada? = null

    /**
     * Antes de buscar a la PC. La respuesta a «¿Llamo a…?» es de aquí aunque ella ya haya vuelto; lo demás, solo si se sabe que no está
     * ([sinPc]): así «pausa» no espera los segundos que tarda en darse por vencida. null: que siga su camino.
     */
    @Synchronized fun antes(texto: String, sinPc: Boolean): Respuesta? {
        val p = llamada
        llamada = null
        if (p != null && reloj() <= p.hasta) {
            when (siONo(texto)) {
                true -> return manos.llama(p.nombre).let { (ok, d) -> if (!ok) Respuesta("No pude llamar: $d.", false) else if (d.startsWith("ok,")) Respuesta(frase(d)) else Respuesta("Llamando a ${p.nombre}.") }
                false -> return Respuesta("Está bien, no llamo.")
                // algo corto que no se entendió se pregunta una vez más; si hablaste de otra cosa, no se llama a nadie
                null -> if (!p.repetida && entiende(texto) == null && Chats.plano(texto).split(" ").size <= 3) {
                    llamada = Llamada(p.nombre, reloj() + ESPERA, true)
                    return Respuesta("No te entendí. ¿Llamo a ${p.nombre}? Di sí o no.", pregunta = true)
                }
            }
        }
        return if (sinPc) responde(texto) else null
    }

    /** La PC no contestó. null: tampoco se entendió aquí. */
    @Synchronized fun responde(texto: String): Respuesta? = when (val o = entiende(texto)) {
        null -> null
        is Orden.Media -> musica(o.accion, manos.musica(o.accion))
        is Orden.Volumen -> when (manos.volumen(o.subir)) {
            true -> Respuesta(if (o.subir) "Listo, subí el volumen." else "Listo, bajé el volumen.")
            false -> Respuesta(if (o.subir) "Ya está al máximo." else "Ya está en silencio.")
            null -> Respuesta("Android no me dejó cambiar el volumen.", false)
        }
        is Orden.Linterna -> if (manos.linterna(o.prende)) Respuesta(if (o.prende) "Linterna encendida." else "Linterna apagada.") else Respuesta("No pude usar la linterna.", false)
        is Orden.Hora -> Respuesta(dice(hora()))
        is Orden.Ayuda -> Respuesta(AYUDA)
        is Orden.Llama -> llama(o.quien)
        is Orden.Anota -> when {
            !manos.anota(o.texto, o.tarea) -> Respuesta("No pude guardarlo en el teléfono.", false)
            o.tarea -> Respuesta("Lo dejé en Pendientes: «${o.texto}». No va a sonar: sin la PC no sé ponerle hora. Puedes ponérsela en la Agenda.")
            else -> Respuesta("Lo dejé en tus notas: «${o.texto}».")
        }
    }

    private fun llama(quien: String): Respuesta {
        if (ContactMatch.isNumber(quien)) return pregunta(quien)
        return when (val r = manos.contacto(quien)) {
            null -> Respuesta("Me falta el permiso de contactos para llamar.", false)
            is ContactMatch.Result.One -> pregunta(r.name)
            is ContactMatch.Result.Many -> Respuesta("Hay varios: ${r.names.joinToString(", ")}. Dime «llama a» y el nombre completo.")
            ContactMatch.Result.None -> Respuesta("No encontré a «$quien» en tus contactos.")
        }
    }

    private fun pregunta(nombre: String): Respuesta { llamada = Llamada(nombre, reloj() + ESPERA); return Respuesta("¿Llamo a $nombre?", pregunta = true) }

    companion object {
        const val ESPERA = 60_000L
        const val AYUDA = "Sin la PC puedo pausar y seguir la música, cambiar de canción, subir o bajar el volumen, llamar a un contacto, prender la linterna, decirte la hora y dejar una nota para cuando vuelva. Para lo demás la necesito encendida."

        private val ANTES = Regex("^(aurora|oye|hey|a ver|por favor|porfa|puedes|podrias|me puedes|me podrias|quiero que|ahora)\\s+")
        private val DESPUES = Regex("\\s+(aurora|por favor|porfa|ahora|ya)$")

        /** Sin signos, mayúsculas, acentos ni cortesías alrededor. */
        private fun corto(t: String): String {
            var s = Chats.plano(t).split(Regex("[^\\p{L}\\p{N}+]+")).filter { it.isNotEmpty() }.joinToString(" ")
            while (true) { val n = s.replace(ANTES, "").replace(DESPUES, ""); if (n == s) return s; s = n }
        }

        private val MUSICA = "(la |el |esa |esta |mi )?(musica|cancion|rola|spotify|playlist|reproduccion)"
        private val FRASES: List<Pair<Regex, Orden>> = listOf(
            "(para|pausa|pausala|pausar|pausa eso|pon pausa|ponle pausa|(pausa|pausar|para|parale a|deten|quita|apaga|calla|ponle pausa a) $MUSICA)" to Orden.Media("pause"),
            "(play|dale play|ponle play|quita la pausa|sigue|continua|reanuda|(pon|ponme|sigue|sigue con|continua|continua con|reanuda|prende|dale play a|quitale la pausa a) $MUSICA|(pon|ponme|sigue con) (algo de )?musica)" to Orden.Media("play"),
            "((la |pon la |pasa a la |dale a la )?siguiente( cancion| rola)?|la que sigue|pon otra|otra cancion|pon otra cancion|(cambia|cambiale|cambia de|cambiale de|cambiale a|cambiale a la|cambia la|pasa|pasale|pasa la|pasa de|salta|saltate|salta la|adelanta|brinca)( esta| esa| la)? (cancion|rola))" to Orden.Media("next"),
            "((la |pon la |vuelve a la |regresa a la )?(anterior|cancion anterior|rola anterior|cancion de antes)|(regresa|regresale|regresa la|regresa a la|atrasa) (cancion|rola)|pon la de antes)" to Orden.Media("previous"),
            "(subele|sube|sube el volumen|subele el volumen|subele al volumen|sube la musica|subele a la musica|subele un poco|mas fuerte|mas volumen|ponlo mas fuerte)" to Orden.Volumen(true),
            "(bajale|baja|baja el volumen|bajale el volumen|bajale al volumen|baja la musica|bajale a la musica|bajale un poco|mas bajo|mas bajito|mas quedito|menos volumen|ponlo mas bajo)" to Orden.Volumen(false),
            "(prende|prendeme|enciende|activa|pon) la (linterna|lampara)( del (telefono|celular))?" to Orden.Linterna(true),
            "(apaga|quita|desactiva) la (linterna|lampara)( del (telefono|celular))?" to Orden.Linterna(false),
            "(que hora es|que horas son|que hora tienes|que horas tienes|dime la hora|dame la hora|la hora)" to Orden.Hora,
            "que (puedes hacer|sabes hacer|haces|puedo hacer|puedo pedirte)( tu)?( sin (la |el |mi )?(pc|computadora|compu|laptop|hub|internet|conexion|red|senal)| con la (pc|computadora|compu) apagada)?" to Orden.Ayuda,
        ).map { (r, o) -> Regex("^$r$") to o }

        private val LLAMA = Regex("^(llama|llamale|llamar|marca|marcale|marcar|hazle una llamada|haz una llamada)( por telefono)? al? (.+)$")
        private val NOTA = Regex("^\\W*(?:aurora\\W+|oye\\W+)*(?:por favor\\W+)?(anota|an[oó]tame|apunta|ap[uú]ntame|toma nota|recu[eé]rdame|acu[eé]rdame)\\b(?:\\s+(?:de\\s+)?que)?(?:\\s+de)?\\s*[:,]?\\s+(.+?)[\\s.]*$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

        /** Qué pide, o null si no es una de las cosas que se pueden hacer sin la PC. */
        fun entiende(texto: String): Orden? {
            val t = corto(texto)
            if (t.isEmpty()) return null
            FRASES.firstOrNull { it.first.matches(t) }?.let { return it.second }
            LLAMA.find(t)?.let { return Orden.Llama(it.groupValues[3]) }
            // lo que se guarda conserva sus mayúsculas y acentos
            NOTA.find(texto.trim())?.let { m ->
                val dicho = m.groupValues[2].trim()
                return Orden.Anota(dicho.replaceFirstChar { it.uppercase() }, Chats.plano(m.groupValues[1]).let { it.startsWith("recuerda") || it.startsWith("acuerda") })
            }
            return null
        }

        private val SI = setOf("si", "si si", "si claro", "claro", "claro que si", "si llama", "si llamale", "si llamalo", "si llamala", "llama", "llamale", "llamalo", "llamala", "si marcale", "marcale",
                               "hazlo", "si hazlo", "dale", "si dale", "adelante", "si adelante", "si porfa", "simon", "correcto", "si a el", "si a ella")
        private val NO = setOf("cancela", "cancelar", "cancelalo", "olvidalo", "dejalo", "mejor no", "nel", "nada", "espera", "todavia no", "ahorita no")

        /** Un sí claro, un no, o null: ante la duda no se llama. */
        fun siONo(texto: String): Boolean? {
            val t = corto(texto)
            return when { t in SI -> true; t in NO || t == "no" || (t.startsWith("no ") && t.split(" ").size <= 4) -> false; else -> null }
        }

        /** «Son las 3:05 de la tarde.» */
        fun dice(t: LocalTime): String {
            val h = (t.hour + 11) % 12 + 1
            val parte = when (t.hour) { in 0..5 -> "la madrugada"; in 6..11 -> "la mañana"; in 12..18 -> "la tarde"; else -> "la noche" }
            return (if (h == 1) "Es la 1" else "Son las $h") + (if (t.minute == 0) "" else ":%02d".format(t.minute)) + " de $parte."
        }

        /** «ok, abrí el marcador: toca llamar» → «Abrí el marcador: toca llamar.» */
        private fun frase(d: String) = d.substringBefore('|').removePrefix("ok,").trim().trimEnd('.').replaceFirstChar { it.uppercase() } + "."

        /** Lo que de verdad pasó con la música, para decirlo. */
        fun musica(accion: String, r: Pair<Boolean, String>): Respuesta {
            val (ok, d) = r
            if (!ok) return Respuesta("No pude: $d.", false)
            if (d.startsWith("ok,")) return Respuesta(frase(d))
            val que = d.substringAfter("|sonando=", "").replace(" — ", ", de ")
            return Respuesta(when {
                accion == "pause" -> "En pausa."
                que.isNotEmpty() -> if (accion == "play") "Suena $que." else "Ahora suena $que."
                accion == "play" -> "Listo, ya suena."
                else -> "Listo, cambié la canción."
            })
        }
    }
}

/** ¿La PC contesta? Lo saben todas las llamadas de [HubClient], y la espera de órdenes pregunta a cada rato. Sin Android. */
class PcViva(private val reloj: () -> Long = { System.nanoTime() / 1_000_000 }) {
    @Volatile private var fallo: Long? = null

    fun contesto() { fallo = null }
    fun noLlego() { fallo = reloj() }
    /** El último intento, hace poco, no llegó a la PC. */
    val caida: Boolean get() = fallo?.let { reloj() - it <= VALE } == true

    companion object {
        private const val VALE = 90_000L

        /** ¿El pedido no alcanzó a llegar a la PC? Si llegó y se cortó, repetirlo aquí podría hacer lo mismo dos veces. */
        fun noSalio(enviado: Boolean, e: Exception): Boolean = !enviado || e is java.net.ConnectException || e is java.net.UnknownHostException || e is java.net.NoRouteToHostException ||
            (e is java.net.SocketTimeoutException && e.message.orEmpty().contains("connect", ignoreCase = true))
    }
}
