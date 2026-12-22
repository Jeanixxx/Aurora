package com.aurora

/**
 * 0.28: lo que Aurora anotó, a la vista. Debajo de su respuesta sale una tarjeta por cosa que cambió en el turno, con su
 * tipo, su texto y su día y hora, como la ves en la Agenda: «Anotado · Recordatorio · Pagar la luz · Mañana · 17:00».
 * El texto sale de tu agenda (la copia del teléfono, ya al día), nunca de lo que escribió el modelo. Sin Android.
 */
data class ReceiptLine(
    val key: String,        // como Item.key / Note.key: para abrirla en la Agenda
    val verb: String,       // «Anotado», «Cambiado», «Hecho»…
    val kind: String,       // «Recordatorio», «Pendiente», «Compra», «Nota»
    val title: String,
    val whenText: String?,  // «Hoy · 17:00», «Mañana», «Vie 26 dic · 11:00»; null sin fecha
    val tone: Tone?,        // el color de su tipo (null en notas)
)

object Receipt {
    const val MAX = 3

    /** Las tarjetas del turno: una por cosa (la última operación manda), hasta [MAX]; lo borrado y lo que ya no está, no. */
    fun lines(ops: List<UiOp>, state: AgendaState, today: String): List<ReceiptLine> {
        val last = LinkedHashMap<String, UiOp>()
        for (op in ops) { last.remove(op.key); last[op.key] = op }   // la última operación de cada cosa, en su orden
        return last.values.mapNotNull { line(it, state, today) }.take(MAX)
    }

    private fun line(op: UiOp, state: AgendaState, today: String): ReceiptLine? {
        val verb = VERBS[op.op] ?: return null   // «deleted» no tiene tarjeta: ya no hay qué enseñar
        if (op.kind == "note") {
            val n = state.note(op.id) ?: return null
            return ReceiptLine(n.key, verb, "Nota", n.text, null, null)
        }
        val i = state.find(if (op.kind == "reminder") Item.Kind.REMINDER else Item.Kind.TASK, op.id) ?: return null
        val kind = when { i.isReminder -> "Recordatorio"; i.isShopping -> "Compra"; else -> "Pendiente" }
        val title = if (i.isShopping && i.qty.isNotBlank()) "${i.title} · ${i.qty}" else i.title
        val tone = when { i.isReminder -> Tone.REMINDER; else -> Tone.TASK }
        return ReceiptLine(i.key, verb, kind, title, whenText(i, today), tone)
    }

    private val VERBS = mapOf("added" to "Anotado", "changed" to "Cambiado", "done" to "Hecho", "reopened" to "Reabierto",
                              "moved" to "Movido", "topped" to "En tus 3 de hoy")

    /** Día y hora como en la Agenda. */
    fun whenText(item: Item, today: String): String? {
        val day = item.day ?: return null
        val label = Agenda.dayLabel(day, today)
        return if (item.time != null) "$label · ${item.time}" else label
    }

    /** Lo que dice la tarjeta al leerla TalkBack. */
    fun spoken(line: ReceiptLine): String =
        "${line.verb}. ${line.kind}: ${line.title}" + (line.whenText?.let { ", " + it.replace(" · ", ", ") } ?: "")
}
