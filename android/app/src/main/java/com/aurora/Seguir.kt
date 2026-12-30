package com.aurora

/**
 * 0.35: después de contestarte por voz, Aurora sigue escuchando unos segundos por si quieres decir algo más, sin volver a llamarla. Aquí se
 * decide cuánto y con qué palabras se termina. Sin Android; lo usan [CarSession] (coche y botones) y [Charla] (la pantalla).
 */
object Seguir {
    const val EN_LA_MANO = 5_000L
    const val MANOS_LIBRES = 8_000L

    /** Cuántas veces seguidas puede quedarse escuchando sin que la llames: con ruido, tampoco es para siempre. */
    const val TOPE = CarSession.MAX_FOLLOW_UPS

    /** Milisegundos para empezar a hablar, o 0 si no se queda escuchando. [musica]: se oiría la canción, no a ti. */
    fun ms(encendido: Boolean, coche: Boolean, audifonos: Boolean, musica: Boolean): Long = when {
        !encendido || musica -> 0L
        coche || audifonos -> MANOS_LIBRES
        else -> EN_LA_MANO
    }

    private val ADORNO = setOf("aurora", "gracias", "muchas", "ok", "okey", "bueno", "va", "vale", "listo", "pues", "perfecto")
    private val FINAL = setOf("", "ya", "ya ya", "ya esta", "ya quedo", "ya es todo", "ya eso es todo", "eso es todo", "eso seria todo", "seria todo", "es todo", "nada", "nada mas", "no",
                              "no nada mas", "no nada", "no eso es todo", "no es todo", "no seria todo", "eso es todo por ahora", "es todo por ahora", "nada mas por ahora", "por ahora no", "por ahora nada mas")

    /** «Gracias», «eso es todo», «ya», «nada más», «listo, gracias»: se acabó la conversación. Frases completas: «ya llegó mi mamá» no lo es. */
    fun despedida(t: String): Boolean {
        val p = Chats.plano(t).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        return p.isNotEmpty() && p.filter { it !in ADORNO }.joinToString(" ") in FINAL
    }

    /** ¿Aurora terminó preguntando? Entonces «ya», «listo» o «no» son la respuesta y se mandan. */
    fun pregunta(respuesta: String, espera: Boolean) = espera || respuesta.trimEnd(' ', '\n', '»', '"').endsWith("?")
}
