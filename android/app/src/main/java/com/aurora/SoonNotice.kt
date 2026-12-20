package com.aurora

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 0.25: «a punto de sonar». [AlarmPlan.SOON_MINUTES] minutos antes de un recordatorio aparece un aviso en curso con la
 * cuenta atrás; en Android 16 se pide como Live Update (chip con los minutos en la barra de estado). Cuando suena el
 * recordatorio, [ReminderReceiver] quita este aviso y pone el de siempre. «Quitar» lo cierra antes.
 * El id del aviso sale de «id/hora» del recordatorio, así el de antes y el de la hora se encuentran.
 */
object SoonNotice {
    private const val CHANNEL = "soon"

    fun show(ctx: Context, key: String, text: String, due: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val at = runCatching { LocalDateTime.parse(due).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull() ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Recordatorio a punto de sonar", NotificationManager.IMPORTANCE_LOW))
        val builder = Notification.Builder(ctx, CHANNEL)
            .setContentTitle(text)
            .setContentText("Suena a las ${due.substring(11, 16)}")
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setOngoing(true)
            .setWhen(at)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountdown(true)
            .setTimeoutAfter(at - System.currentTimeMillis() + 60_000)   // por si el recordatorio no llega a sonar
            .addAction(SoonReceiver.dismiss(ctx, key))
        nm.notify(id(key), LiveUpdate.request(builder).build())
    }

    fun clear(ctx: Context, key: String) {
        ctx.getSystemService(NotificationManager::class.java)?.cancel(id(key))
    }

    private fun id(key: String) = ("soon:$key").hashCode()
}

/** La alarma de «a punto de sonar» y su botón «Quitar». */
class SoonReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(KEY) ?: return
        if (intent.action == DISMISS) { SoonNotice.clear(context, key); return }
        SoonNotice.show(context, key, intent.getStringExtra(TEXT) ?: return, intent.getStringExtra(DUE) ?: return)
    }

    companion object {
        const val KEY = "key"
        const val TEXT = "text"
        const val DUE = "due"
        private const val DISMISS = "com.aurora.SOON_DISMISS"

        fun dismiss(ctx: Context, key: String): Notification.Action {
            val intent = Intent(ctx, SoonReceiver::class.java).setAction(DISMISS).putExtra(KEY, key)
                .setData(android.net.Uri.parse("aurora://soon-dismiss/$key"))
            val pending = PendingIntent.getBroadcast(ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return Notification.Action.Builder(Icon.createWithResource(ctx, android.R.drawable.ic_menu_close_clear_cancel), "Quitar", pending).build()
        }
    }
}
