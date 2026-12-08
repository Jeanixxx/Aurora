package com.aurora

/** Historial de la conversación en memoria, compartido: lo que Aurora hablas en el coche aparece luego en el chat. */
object Conversation {
    data class Msg(val mine: Boolean, val text: String, val ok: Boolean = true)

    private val items = mutableListOf<Msg>()

    @Synchronized fun add(m: Msg) { items.add(m); if (items.size > 200) items.removeAt(0) }
    @Synchronized fun all(): List<Msg> = items.toList()
    @Synchronized fun size(): Int = items.size
}
