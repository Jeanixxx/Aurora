package com.aurora

/**
 * Qué notificaciones le interesan a Aurora. La música que suena, las descargas o las apps sin texto visible
 * no son mensajes para ti: leerlas en el resumen solo mete ruido. Sin Android para poder probarla en la JVM.
 */
object NotificationFilter {
    private val NOISE = setOf("transport", "progress", "service", "status", "sys", "recommendation", "promo", "navigation", "stopwatch")
    private val PEOPLE = setOf("msg", "email", "call", "event", "reminder", "alarm", "social")

    /** [category] es el de Android (Notification.category), p. ej. "msg" o "transport"; null si la app no lo declara. */
    fun keep(category: String?, ongoing: Boolean, groupSummary: Boolean, hasText: Boolean): Boolean = when {
        ongoing || groupSummary -> false
        category in NOISE -> false
        !hasText && category !in PEOPLE -> false    // sin texto y de una app que no es de mensajes (p. ej. Opera): no aporta
        else -> true
    }
}
