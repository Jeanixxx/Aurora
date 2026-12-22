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
    fun lines(ops: List<UiOp>, state: AgendaState, today: String): List<ReceiptLine> = TODO()

    /** Día y hora como en la Agenda. */
    fun whenText(item: Item, today: String): String? = TODO()

    /** Lo que dice la tarjeta al leerla TalkBack. */
    fun spoken(line: ReceiptLine): String = TODO()
}
