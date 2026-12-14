package com.aurora

/** Historial de la conversación en memoria, compartido: lo que Aurora hablas en el coche aparece luego en el chat. */
object Conversation {
    data class Msg(val mine: Boolean, val text: String, val ok: Boolean = true)

    private val items = mutableListOf<Msg>()
    private var added = 0   // cuántos han entrado en total: el tamaño se queda en 200 y no sirve para saber qué es nuevo

    /** La pantalla se suscribe mientras está abierta para pintar lo que llegue desde otro lado (modo coche, recordatorios). */
    @Volatile var onAdd: (() -> Unit)? = null

    fun add(m: Msg) {
        synchronized(this) { items.add(m); added++; if (items.size > 200) items.removeAt(0) }
        ChatArchive.append(m)   // la pantalla solo conserva 200; el archivo, todo
        onAdd?.invoke()
    }
    @Synchronized fun all(): List<Msg> = items.toList()
    @Synchronized fun total(): Int = added
    /** Lo que entró después de [mark] (un valor anterior de [total]) y todavía se conserva. */
    @Synchronized fun since(mark: Int): List<Msg> = items.takeLast((added - mark).coerceIn(0, items.size))
}
