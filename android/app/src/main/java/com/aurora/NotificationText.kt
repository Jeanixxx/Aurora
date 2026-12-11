package com.aurora

/**
 * Arma el texto de una notificación con TODOS sus mensajes (WhatsApp junta varios en una sola), no solo el último.
 * Sin Android para poder probarlo en la JVM.
 */
object NotificationText {
    const val MAX = 3500   // el hub acepta 4000

    /**
     * [messages]: (quién lo mandó, texto) de la conversación, del más viejo al más nuevo; vacío si la app no los da.
     * [lines]: líneas de una notificación tipo bandeja (correo). [fallback]: el texto simple de la notificación.
     * En un chat de una sola persona el nombre ya va en el título: solo se antepone si es un grupo (remitentes varios).
     */
    fun build(chat: String?, messages: List<Pair<String?, String>>, lines: List<String>, fallback: String?): String? {
        val msgs = messages.filter { it.second.isNotBlank() }
        val text = when {
            msgs.isNotEmpty() -> {
                val group = msgs.mapNotNull { it.first }.distinct().let { s -> s.size > 1 || (s.size == 1 && s[0] != chat) }
                msgs.joinToString("\n") { (who, t) -> if (group && who != null) "$who: $t" else t }
            }
            lines.any { it.isNotBlank() } -> lines.filter { it.isNotBlank() }.joinToString("\n")
            else -> fallback?.takeIf { it.isNotBlank() }
        } ?: return null
        // si no cabe, se quedan los más recientes (el final), que son los que importan
        return if (text.length <= MAX) text else "…" + text.takeLast(MAX - 1)
    }
}
