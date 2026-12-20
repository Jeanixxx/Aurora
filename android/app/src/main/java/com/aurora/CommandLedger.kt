package com.aurora

/**
 * Acuse de las órdenes del hub (0.24.3). En cada vuelta de GET /commands el teléfono le dice al hub qué órdenes recibió
 * en la vuelta anterior (ack); las que el hub mandó y no aparecen se perdieron en el camino (la red se cayó con la espera
 * abierta) y el hub las vuelve a mandar. Si una llega dos veces, aquí se reconoce y se hace una sola vez.
 */
class CommandLedger(private val keep: Int = 200) {
    private val seen = LinkedHashSet<String>()

    /** Los ids de la última vuelta recibida, para mandarlos en la siguiente. */
    var ack: String = ""
        private set

    /** Recibió una vuelta con estos ids: devuelve los que son nuevos (los demás ya se hicieron antes). */
    fun receive(ids: List<String>): Set<String> {
        ack = ids.filter { it.isNotEmpty() }.joinToString(",")
        val fresh = ids.filter { it.isNotEmpty() && seen.add(it) }.toSet()
        while (seen.size > keep) seen.remove(seen.first())
        return fresh
    }
}
