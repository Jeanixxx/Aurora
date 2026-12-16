package com.aurora

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri

/** Los botones «Hecho» y «En 10 minutos» de un recordatorio. */
class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = intent.getStringExtra(TEXT) ?: return
        context.getSystemService(NotificationManager::class.java)?.cancel(text.hashCode())
        if (intent.action == LATER) PhoneAlarms.snooze(context, text.removePrefix(Notifier.REMINDER_PREFIX))
        if (intent.action == DONE) {   // el hub lo anota: «¿qué no hice hoy?» sabe cuáles sí hiciste
            HubClient.load(context)
            HubClient.post("/reminders/done", org.json.JSONObject().put("text", text).toString())
        }
    }

    companion object {
        const val DONE = "com.aurora.REMINDER_DONE"
        const val LATER = "com.aurora.REMINDER_LATER"
        private const val TEXT = "text"

        fun action(ctx: Context, text: String, what: String, label: String): Notification.Action {
            val intent = Intent(ctx, ReminderActionReceiver::class.java)
                .setAction(what).setData(Uri.parse("aurora://action/" + text.hashCode())).putExtra(TEXT, text)
            val pending = PendingIntent.getBroadcast(ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return Notification.Action.Builder(Icon.createWithResource(ctx, android.R.drawable.ic_popup_reminder), label, pending).build()
        }
    }
}
