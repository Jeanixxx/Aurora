package com.aurora

/**
 * 0.30: el timbre (ntfy por UnifiedPush), sin Android (se prueba en la JVM). Qué app del teléfono hace de distribuidor y
 * qué dice el panel de conexiones. El timbre solo despierta a Aurora; la orden llega después por GET /commands.
 */
object TimbreElige {
    const val NTFY = "io.heckel.ntfy"
    enum class Tono { ON, WARN, OFF }

    /** La app de ntfy si está; si no, el primer distribuidor que no sea la propia Aurora; null si no hay ninguno. */
    fun elegir(distribuidores: List<String>, propio: String): String? =
        distribuidores.firstOrNull { it == NTFY } ?: distribuidores.firstOrNull { it.isNotBlank() && it != propio }

    /** El estado para el panel: [distribuidor] elegido (o null), [direccion] que dio y si el hub ya la tiene ([enviada]). */
    fun estado(distribuidor: String?, direccion: String, enviada: Boolean, fallo: String = ""): Pair<Tono, String> = when {
        distribuidor == null -> Tono.WARN to "Instala ntfy y toca aquí: así las órdenes llegan aunque el teléfono duerma"
        fallo.isNotBlank() && direccion.isBlank() -> Tono.WARN to "ntfy no aceptó el registro ($fallo). Toca para reintentar"
        direccion.isBlank() -> Tono.WARN to "Esperando a que ntfy dé la dirección. Toca para reintentar"
        !enviada -> Tono.WARN to "El hub aún no tiene la dirección del timbre. Toca para mandarla"
        else -> Tono.ON to "Con ntfy: las órdenes llegan aunque el teléfono duerma"
    }
}
