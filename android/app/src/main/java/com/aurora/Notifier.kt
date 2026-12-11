package com.aurora

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/** Muestra los recordatorios del hub como notificaciones; AuroraListener además los lee en voz alta cuando Aurora está en uso. */
object Notifier {
    private const val CHANNEL = "reminders"

    fun reminder(ctx: Context, text: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Recordatorios", NotificationManager.IMPORTANCE_HIGH))
        val n = Notification.Builder(ctx, CHANNEL)
            .setContentTitle("Aurora")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))   // resumen largo: se lee completo
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setAutoCancel(true)
            .build()
        nm.notify(text.hashCode(), n)
    }
}
