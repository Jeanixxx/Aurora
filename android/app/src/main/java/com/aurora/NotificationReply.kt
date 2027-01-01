package com.aurora

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import org.json.JSONObject

/**
 * «Responder» en las notificaciones de Aurora: escribes desde la barra y Aurora contesta en la misma notificación,
 * sin abrir la app. Lo escrito pasa por el hub igual que en el chat (lo que pide un sí lo sigue pidiendo).
 */
class NotificationReply : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val said = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY)?.toString()?.trim().orEmpty()
        val id = intent.getIntExtra(ID, 0)
        if (said.isEmpty()) return
        val app = context.applicationContext
        show(app, id, "Tú: $said\nPensando…", reply = false)   // la barra deja de girar: ya se recibió
        val done = goAsync()
        Thread {
            try {
                HubClient.load(app)
                Conversation.add(Conversation.Msg(true, said))
                val r = HubClient.call("POST", "/utterance", JSONObject().put("text", said).put("voice", false).put("bloqueado", Desbloqueo.bloqueado(app)).toString())
                val answer = if (r.ok) runCatching { JSONObject(r.body).getString("reply") }.getOrDefault("Listo.") else HubClient.explain(r)
                Conversation.add(Conversation.Msg(false, answer, r.ok))
                show(app, id, answer, reply = true)
            } finally {
                done.finish()
            }
        }.start()
    }

    companion object {
        private const val KEY = "said"
        private const val ID = "notification"
        private const val CHANNEL = "reminders"
        const val ACTION = "com.aurora.NOTIFICATION_REPLY"

        /** El botón «Responder» con su campo de texto. */
        fun action(ctx: Context, notificationId: Int): Notification.Action {
            val intent = Intent(ctx, NotificationReply::class.java).setAction(ACTION)
                .setData(Uri.parse("aurora://reply/$notificationId")).putExtra(ID, notificationId)
            // MUTABLE es obligatorio aquí: Android escribe en el intent lo que tecleaste
            val pending = PendingIntent.getBroadcast(ctx, notificationId, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val input = RemoteInput.Builder(KEY).setLabel("Escríbele a Aurora").build()
            return Notification.Action.Builder(Icon.createWithResource(ctx, android.R.drawable.ic_menu_send), "Responder", pending)
                .addRemoteInput(input).build()
        }

        private fun show(ctx: Context, id: Int, text: String, reply: Boolean) {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            val n = Notification.Builder(ctx, CHANNEL)
                .setContentTitle("Aurora")
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
            if (reply) n.addAction(action(ctx, id))
            nm.notify(id, n.build())
        }
    }
}
