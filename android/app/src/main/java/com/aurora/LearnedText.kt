package com.aurora

/** Textos de «Lo que sé de ti». Sin Android para poder probarlos en la JVM. */
object LearnedText {
    const val EMPTY = "Todavía no sé nada de ti. Cuando me cuentes cosas o las use contigo, aparecerán aquí y podrás borrarlas."

    fun count(n: Int) = if (n == 1) "1 cosa" else "$n cosas"

    /** Confirmación específica (no un «¿seguro?» genérico): dice cuánto se pierde. */
    fun confirmAll(n: Int) = "¿Borrar ${count(n)}? No se puede deshacer."

    fun status(n: Int, serverReachable: Boolean = true) = when {
        !serverReachable -> "No pude consultar el hub"
        n == 0 -> "Aún no sé nada de ti"
        else -> "Sé ${count(n)} de ti. Tócalo para verlas"
    }
}
