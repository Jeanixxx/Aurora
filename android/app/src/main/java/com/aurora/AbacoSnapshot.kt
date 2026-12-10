package com.aurora

/** Qué hacer con la respuesta de Ábaco. Sin Android para poder probarla en la JVM. */
object AbacoSnapshot {
    const val NOT_INSTALLED = "no_instalada"
    const val DISABLED = "apagada"
    const val EMPTY = "vacia"

    /**
     * [enabled] es null si Ábaco no respondió (no está instalada o no hay ventanilla).
     * Devuelve (ok, detalle): con ok, el detalle es la copia en JSON; si no, el motivo para que el hub lo explique.
     */
    fun interpret(enabled: Int?, json: String?): Pair<Boolean, String> = when {
        enabled == null -> false to NOT_INSTALLED
        enabled == 0 -> false to DISABLED
        json.isNullOrBlank() -> false to EMPTY
        else -> true to json
    }
}
