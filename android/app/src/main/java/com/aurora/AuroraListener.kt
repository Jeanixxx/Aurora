package com.aurora

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicInteger

/**
 * Envía cada notificación al hub y, mientras está conectado, consulta GET /commands cada 3 s:
 * ejecuta respuestas ya CONFIRMADAS por el usuario (y reporta el resultado real) y muestra recordatorios.
 */
class AuroraListener : NotificationListenerService() {
    private val generation = AtomicInteger(0)

    override fun onListenerConnected() {
        HubClient.load(applicationContext)
        val mine = generation.incrementAndGet()   // un solo ciclo vivo aunque Android reconecte el servicio
        Thread {
            while (generation.get() == mine) {
                try {
                    // sin contraseña guardada no hay nada que consultar (evita llenar el hub de 401)
                    if (HubClient.token.isNotEmpty()) {
                        val r = HubClient.call("GET", "/commands")
                        if (r.ok) handle(r.body)
                    }
                } catch (e: Exception) {
                    // una orden mal formada no debe matar el ciclo que entrega respuestas y recordatorios
                }
                Thread.sleep(3000)
            }
        }.start()
    }

    override fun onListenerDisconnected() {
        generation.incrementAndGet()
    }

    private fun handle(body: String) {
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            try { execute(c) } catch (e: Exception) {
                val id = c.optString("id")
                if (id.isNotEmpty()) report(id, false, "la orden llegó incompleta: ${e.message}")
            }
        }
    }

    private fun report(id: String, ok: Boolean, detail: String) {
        HubClient.post("/results", JSONObject().put("id", id).put("ok", ok).put("detail", detail).toString())
    }

    private fun execute(c: JSONObject) {
        val ctx = applicationContext
        val result: Pair<Boolean, String> = when (c.optString("type")) {
            "reply" -> ReplyExecutor.reply(ctx, c.getString("chat"), c.getString("text"))
            "event" -> CalendarWriter.add(ctx, c.getString("title"), c.getString("start"), c.getString("end"))
            "navigate" -> PhoneActions.navigate(ctx, c.getString("destination"))
            "call" -> PhoneActions.call(ctx, c.getString("contact"))
            "music" -> PhoneActions.music(ctx, c.getString("query"), c.optString("app", "spotify"))
            "open_app" -> PhoneActions.openApp(ctx, c.getString("name"))
            "media" -> PhoneActions.media(ctx, c.getString("action"))
            "abaco" -> AbacoReader.read(ctx)   // solo lectura de la copia que Ábaco comparte
            "speak" -> {
                val text = c.optString("text")
                Notifier.reminder(ctx, text)
                Conversation.add(Conversation.Msg(false, text)) // queda también en el chat
                // Se lee en voz alta solo si Aurora está en uso (modo coche o app abierta); si no, queda la notificación
                if (CarVoiceService.running || MainActivity.visible) {
                    AuroraVoice.init(ctx)
                    AuroraVoice.say(text)
                }
                return   // un recordatorio no espera acuse
            }
            // hub más nuevo que la app: se dice en vez de callar, para que el hub no espere en vano
            else -> false to "esta versión de Aurora no sabe hacer «${c.optString("type")}»; actualiza la app"
        }
        report(c.getString("id"), result.first, result.second)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val extras = sbn.notification.extras
        val text = extras.getCharSequence("android.text")?.toString()?.takeIf { it.isNotBlank() }
        // sin música que suena, descargas ni apps sin texto visible: solo lo que de verdad es para ti
        if (!NotificationFilter.keep(
                sbn.notification.category, sbn.isOngoing,
                sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0, text != null,
            )
        ) return
        val body = JSONObject()
            .put("app", sbn.packageName)
            .put("chat", extras.getCharSequence("android.title")?.toString())
            .put("text", text ?: JSONObject.NULL)
            .put("key", sbn.key)
            .put("ts", LocalDateTime.now().toString())
        HubClient.post("/notifications", body.toString())
        ReplyExecutor.remember(sbn)
    }
}
