package com.aurora

import org.json.JSONObject
import java.text.Normalizer

/**
 * 0.35: el paso listo de un pendiente: lo que Aurora deja preparado para hacerlo de un toque («Escríbele a Ana», «Llama al taller»,
 * «Cómo llegar»). El botón ya enseña a quién y qué texto: tocarlo es la aprobación. Sin Android; quien lo hace es [PasoTelefono].
 */
data class Paso(val kind: String, val who: String, val text: String = "", val label: String = "") {
    fun json(): JSONObject = JSONObject().put("kind", kind).put("who", who).put("text", text).put("label", label)

    companion object {
        const val MENSAJE = "message"
        const val LLAMADA = "call"
        const val RUTA = "navigate"
        const val COMPRA = "shop"
        const val CITA = "appointment"
        private val DEL_TELEFONO = setOf(MENSAJE, LLAMADA, RUTA)
        /** Comprar y agendar los hace la pantalla (hojas.js), sin salir de Aurora. */
        val CLASES = DEL_TELEFONO + setOf(COMPRA, CITA)

        /** null si no viene, o si es algo que esta versión no sabe hacer: mejor sin botón que con uno que no sirve. */
        fun de(o: JSONObject?): Paso? {
            o ?: return null
            fun t(k: String) = if (o.isNull(k)) "" else o.optString(k).trim()
            return Paso(t("kind"), t("who"), t("text"), t("label")).takeIf { it.falta() == null }
        }
    }

    /** ¿Lo hace el teléfono ([PasoTelefono])? Si no, la pantalla. */
    val delTelefono: Boolean get() = kind in DEL_TELEFONO

    /** Lo que le falta para poder hacerse, dicho para la persona; null si está completo. */
    fun falta(): String? = when {
        kind !in CLASES -> "Esta versión de Aurora no sabe hacer ese paso."
        !delTelefono -> null
        who.isEmpty() -> if (kind == RUTA) "Falta a dónde ir." else "Falta a quién."
        kind == MENSAJE && text.isEmpty() -> "Falta qué escribirle."
        else -> null
    }
}

/** Un renglón de los contactos. [id]: el del contacto; quien tiene varios números sale varias veces, con el mejor primero. */
data class Contacto(val id: Long, val nombre: String, val numero: String)

/** A quién escribirle. Para un mensaje no basta con que se parezca: el nombre debe ser el mismo y de una sola persona. */
object PasoContacto {
    sealed class Quien {
        /** [numeros]: los suyos, el mejor primero. */
        data class Uno(val nombre: String, val numeros: List<String>) : Quien()
        /** No se adivina: esto es lo que se le dice, con los candidatos. */
        data class No(val porque: String) : Quien()
    }

    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().trim().replace(Regex("\\s+"), " ")

    fun elige(who: String, contactos: List<Contacto>): Quien {
        if (ContactMatch.isNumber(who)) return Quien.Uno(who, listOf(who))
        val iguales = contactos.filter { norm(it.nombre) == norm(who) }.groupBy { it.id }.values.toList()
        // la misma persona guardada dos veces (con el mismo número) sigue siendo una
        val distintos = iguales.distinctBy { l -> l.mapNotNull { Telefono.internacional(it.numero) ?: it.numero }.toSet() }
        if (distintos.size == 1) return Quien.Uno(distintos[0][0].nombre, distintos[0].map { it.numero })
        if (distintos.size > 1) return Quien.No("Tienes ${distintos.size} contactos que se llaman «${distintos[0][0].nombre}»: ${distintos.joinToString(", ") { it[0].numero }}. Cámbiale el nombre a uno.")
        return when (val r = ContactMatch.pick(who, contactos.map { it.nombre })) {
            is ContactMatch.Result.None -> Quien.No("No encontré a «$who» en tus contactos.")
            is ContactMatch.Result.One -> Quien.No("No tengo a «$who» con ese nombre exacto. ¿Es ${r.name}?")
            is ContactMatch.Result.Many -> Quien.No("Hay varios: ${r.names.joinToString(", ")}. ¿Cuál?")
        }
    }
}

/** Números de teléfono como los pide WhatsApp (wa.me): con lada de país y solo dígitos. */
object Telefono {
    private const val MX = "52"

    /**
     * null si no se puede saber el número completo: no se adivina la lada. Sin lada de país se entiende México: 10 dígitos, con o sin
     * el 01, 044 o 045 de antes. El «1» que llevaban los celulares de México tras el 52 ya no se usa y se quita.
     */
    fun internacional(numero: String): String? {
        val s = numero.trim().substringBefore(',').substringBefore(';')   // «,123»: una extensión que se marca después
        if (s.any { it == '*' || it == '#' || it.isLetter() }) return null
        val d = s.filter { it in '0'..'9' }
        if (s.startsWith("+") || d.startsWith("00")) return conPais(if (s.startsWith("+")) d else d.drop(2))
        return when {
            d.length == 10 && d[0] != '0' -> MX + d
            d.length == 12 && d.startsWith("01") -> MX + d.drop(2)
            d.length == 13 && (d.startsWith("044") || d.startsWith("045")) -> MX + d.drop(3)
            (d.length == 12 || d.length == 13) && d.startsWith(MX) -> conPais(d)
            else -> null
        }
    }

    private fun conPais(d: String): String? = when {
        d.startsWith(MX) -> when {
            d.length == 12 -> d
            d.length == 13 && d[2] == '1' -> MX + d.drop(3)
            else -> null
        }
        d.length in 8..15 && d[0] != '0' -> d
        else -> null
    }
}
