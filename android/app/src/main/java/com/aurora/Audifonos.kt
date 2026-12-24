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
    fun conMicrofono(tipos: List<Int>): Int? = TODO()

    /** ¿Hay audífonos Bluetooth conectados, aunque sea solo para oír? */
    fun hay(tipos: List<Int>): Boolean = TODO()

    /** Cuántos milisegundos faltan para poder hablar sin que se pierda la primera palabra, tras cerrar el micrófono en [cerrado]. */
    fun falta(ahora: Long, cerrado: Long): Long = TODO()

    /** Según el paquete que Android abriría con el botón. */
    fun dueno(paquete: String?, propio: String): Dueno = TODO()

    /** El estado y el texto de la fila «Audífonos» del panel. */
    fun fila(nombre: String?, dueno: Dueno): Pair<String, String> = TODO()
}
