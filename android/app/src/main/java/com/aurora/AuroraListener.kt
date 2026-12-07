package com.aurora

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONObject
import java.time.Instant

/** Envía cada notificación al hub. SIN COMPILAR NI PROBAR en un dispositivo (ver ledger). */
class AuroraListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val text = extras.getCharSequence("android.text")?.toString()?.takeIf { it.isNotBlank() }
        val body = JSONObject()
            .put("app", sbn.packageName)
            .put("chat", extras.getCharSequence("android.title")?.toString())
            .put("text", text ?: JSONObject.NULL)
            .put("key", sbn.key)
            .put("ts", Instant.now().toString())
        HubClient.post("/notifications", body.toString())
        ReplyExecutor.remember(sbn)
    }
}
