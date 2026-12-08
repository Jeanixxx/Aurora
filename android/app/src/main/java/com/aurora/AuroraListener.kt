package com.aurora

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * Envía cada notificación al hub y, mientras el servicio está conectado, consulta
 * GET /commands cada 3 s para ejecutar respuestas ya CONFIRMADAS por el usuario.
 * SIN COMPILAR NI PROBAR en un dispositivo.
 */
class AuroraListener : NotificationListenerService() {
    @Volatile private var polling = false

    override fun onListenerConnected() {
        HubClient.load(applicationContext)
        polling = true
        Thread {
            while (polling) {
                HubClient.get("/commands") { body -> handle(body) }
                Thread.sleep(3000)
            }
        }.start()
    }

    override fun onListenerDisconnected() { polling = false }

    private fun handle(body: String) {
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            if (c.optString("type") == "reply") {
                val (ok, detail) = ReplyExecutor.reply(applicationContext, c.getString("chat"), c.getString("text"))
                HubClient.post("/results", JSONObject().put("id", c.getString("id")).put("ok", ok).put("detail", detail).toString())
            }
            // "speak" (recordatorios) se atiende en la etapa 2 con la voz del teléfono
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val extras = sbn.notification.extras
        val text = extras.getCharSequence("android.text")?.toString()?.takeIf { it.isNotBlank() }
        val body = JSONObject()
            .put("app", sbn.packageName)
            .put("chat", extras.getCharSequence("android.title")?.toString())
            .put("text", text ?: JSONObject.NULL)
            .put("key", sbn.key)
            .put("ts", Instant.now().toString().removeSuffix("Z"))
        HubClient.post("/notifications", body.toString())
        ReplyExecutor.remember(sbn)
    }
}
