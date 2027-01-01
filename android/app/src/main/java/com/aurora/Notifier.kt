package com.aurora

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/** Muestra los recordatorios del hub como notificaciones; AuroraListener además los lee en voz alta cuando Aurora está en uso. */
object Notifier {
    private const val CHANNEL = "reminders"
    const val REMINDER_PREFIX = "Recordatorio: "

    /** [nota]: una aclaración que solo se ve (0.35.2); los botones siguen llevando [text], con el que el hub reconoce el recordatorio. */
    fun reminder(ctx: Context, text: String, nota: String = "") {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Recordatorios", NotificationManager.IMPORTANCE_HIGH))
        val n = Notification.Builder(ctx, CHANNEL)
            .setContentTitle("Aurora")
            .setContentText(text + nota)
            .setStyle(Notification.BigTextStyle().bigText(text + nota))   // resumen largo: se lee completo
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setAutoCancel(true)
        if (text.startsWith(REMINDER_PREFIX)) {
            n.addAction(ReminderActionReceiver.action(ctx, text, ReminderActionReceiver.DONE, "Hecho"))
            n.addAction(ReminderActionReceiver.action(ctx, text, ReminderActionReceiver.LATER, "En 10 minutos"))
        }
        n.addAction(NotificationReply.action(ctx, text.hashCode()))   // contestarle sin abrir la app
        nm.notify(text.hashCode(), n.build())
    }
}
