package com.aurora

/**
 * 0.31 (fase 4 del plan): qué comando de sistema hace cada ajuste que Aurora puede cambiar con Shizuku. Lista cerrada:
 * nada fuera de aquí corre, pida lo que pida el hub. Sin Android (se prueba en la JVM). Lo que puede dejar al teléfono
 * sin red ya lo preguntó el hub (phone_tools.py, SIN_RED).
 */
object AjustesTelefono {
    val NOMBRES = setOf("wifi", "bluetooth", "datos", "avion", "no_molestar", "rotacion", "brillo")

    /** Los comandos para [ajuste] = [valor] (on/off, o 0 a 100 para el brillo), en orden; null si no es válido. */
    fun comandos(ajuste: String, valor: String): List<List<String>>? {
        if (ajuste == "brillo") {
            val pct = valor.toIntOrNull()?.takeIf { it in 0..100 } ?: return null
            val nivel = (pct * 255 + 50) / 100   // Android guarda el brillo de 0 a 255
            return listOf(listOf("settings", "put", "system", "screen_brightness_mode", "0"),
                          listOf("settings", "put", "system", "screen_brightness", nivel.toString()))
        }
        val on = when (valor) { "on" -> true; "off" -> false; else -> return null }
        return when (ajuste) {
            "wifi" -> listOf(listOf("cmd", "wifi", "set-wifi-enabled", if (on) "enabled" else "disabled"))
            "bluetooth" -> listOf(listOf("cmd", "bluetooth_manager", if (on) "enable" else "disable"))
            "datos" -> listOf(listOf("svc", "data", if (on) "enable" else "disable"))
            "avion" -> listOf(listOf("cmd", "connectivity", "airplane-mode", if (on) "enable" else "disable"))
            "no_molestar" -> listOf(listOf("cmd", "notification", "set_dnd", if (on) "priority" else "off"))
            "rotacion" -> listOf(listOf("settings", "put", "system", "accelerometer_rotation", if (on) "1" else "0"))
            else -> null
        }
    }

    enum class Estado { SIN_SHIZUKU, APAGADO, SIN_PERMISO, LISTO }

    /** El texto del panel de conexiones. */
    fun texto(e: Estado): Pair<TimbreElige.Tono, String> = when (e) {
        Estado.SIN_SHIZUKU -> TimbreElige.Tono.WARN to "Instala Shizuku y toca aquí para que Aurora cambie wifi, brillo o no molestar"
        Estado.APAGADO -> TimbreElige.Tono.WARN to "Shizuku está apagado. Ábrelo y enciéndelo con la depuración inalámbrica"
        Estado.SIN_PERMISO -> TimbreElige.Tono.WARN to "Falta darle permiso a Aurora en Shizuku. Toca para darlo"
        Estado.LISTO -> TimbreElige.Tono.ON to "Puede cambiar wifi, bluetooth, datos, modo avión, no molestar, giro y brillo"
    }
}
