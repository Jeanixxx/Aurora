package com.aurora

/** Qué hacer con la respuesta de Ábaco. Sin Android para poder probarla en la JVM. */
object AbacoSnapshot {
    const val NOT_INSTALLED = "no_instalada"
    const val DISABLED = "apagada"
    const val EMPTY = "vacia"
    const val SIGNATURE = "firma"

    enum class Tone { ON, WARN, OFF }

    /** Texto del panel de conexiones a partir del resultado de [interpret]. */
    fun status(ok: Boolean, detail: String): Pair<Tone, String> = when {
        ok -> Tone.ON to "Conectada. Aurora puede consultar y anotar tus movimientos"
        detail == NOT_INSTALLED -> Tone.OFF to "Ábaco no está instalada en este teléfono"
        detail == SIGNATURE -> Tone.WARN to "En Ábaco apaga y enciende Compartir con Aurora: cambió la firma de la app"
        detail == DISABLED -> Tone.WARN to "Actívalo en Ábaco: Ajustes → Compartir con Aurora. Tócalo para abrir Ábaco"
        else -> Tone.WARN to "Abre Ábaco una vez para que deje su copia. Tócalo para abrirla"
    }

    /**
     * [enabled] es null si Ábaco no respondió (no está instalada o no hay ventanilla).
     * Devuelve (ok, detalle): con ok, el detalle es la copia en JSON; si no, el motivo para que el hub lo explique.
     */
    fun interpret(enabled: Int?, json: String?): Pair<Boolean, String> = when {
        enabled == null -> false to NOT_INSTALLED
        enabled == 0 -> false to DISABLED
        enabled == 2 -> false to SIGNATURE
        json.isNullOrBlank() -> false to EMPTY
        else -> true to json
    }
}
