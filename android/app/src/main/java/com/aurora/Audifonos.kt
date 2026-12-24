package com.aurora

/**
 * 0.33: qué audífonos usar para oírte, cuánto esperar para hablar y qué dice el panel. Sin Android, para probarlo en la JVM; quien
 * lo pega con el teléfono es [RutaAudifonos].
 */
object Audifonos {
    // los números de AudioDeviceInfo.TYPE_*
    const val LLAMADA = 7      // Bluetooth clásico con micrófono (el canal de las llamadas)
    const val MUSICA = 8       // Bluetooth clásico, solo para oír
    const val BAJO_CONSUMO = 26   // Bluetooth LE Audio, con micrófono

    const val ASIENTA = 700L   // lo que tarda el sonido de la música en volver tras cerrar el micrófono

    /** Quién atiende hoy el botón de los audífonos. */
    enum class Dueno { AURORA, ELIGE, OTRA, NADIE }

    /** El tipo de audífono con micrófono que conviene, o null si se oye con el del teléfono. */
    fun conMicrofono(tipos: List<Int>): Int? = listOf(BAJO_CONSUMO, LLAMADA).firstOrNull { it in tipos }

    /** ¿Hay audífonos Bluetooth conectados, aunque sea solo para oír? */
    fun hay(tipos: List<Int>): Boolean = tipos.any { it == LLAMADA || it == MUSICA || it == BAJO_CONSUMO }

    /** Cuántos milisegundos faltan para poder hablar sin que se pierda la primera palabra, tras cerrar el micrófono en [cerrado]. */
    fun falta(ahora: Long, cerrado: Long): Long =
        if (cerrado == 0L || ahora < cerrado) 0L else (ASIENTA - (ahora - cerrado)).coerceAtLeast(0L)

    /** Según el paquete que Android abriría con el botón. */
    fun dueno(paquete: String?, propio: String): Dueno = when (paquete) {
        null -> Dueno.NADIE
        propio -> Dueno.AURORA
        "android", "com.android.intentresolver" -> Dueno.ELIGE   // hay varias y Android preguntaría cuál
        else -> Dueno.OTRA
    }

    /** El estado y el texto de la fila «Audífonos» del panel. */
    fun fila(nombre: String?, dueno: Dueno): Pair<String, String> = when (dueno) {
        Dueno.AURORA -> if (nombre != null) "on" to "$nombre: mantén presionado su botón" else "wait" to "Listos: conéctalos y mantén presionado su botón"
        Dueno.ELIGE -> "warn" to "Elige Aurora y luego «Siempre»"
        Dueno.OTRA -> "warn" to "Su botón abre otra app"
        Dueno.NADIE -> "warn" to "Su botón todavía no abre a Aurora"
    }
}
