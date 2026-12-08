package com.aurora

/** Historial de la conversación en memoria, compartido: lo que Aurora hablas en el coche aparece luego en el chat. */
object Conversation {
    data class Msg(val mine: Boolean, val text: String, val ok: Boolean = true)

    private val items = mutableListOf<Msg>()

    /** La pantalla se suscribe mientras está abierta para pintar lo que llegue desde otro lado (modo coche, recordatorios). */
    @Volatile var onAdd: (() -> Unit)? = null

    fun add(m: Msg) {
        synchronized(this) { items.add(m); if (items.size > 200) items.removeAt(0) }
        onAdd?.invoke()
    }
    @Synchronized fun all(): List<Msg> = items.toList()
    @Synchronized fun size(): Int = items.size
}
