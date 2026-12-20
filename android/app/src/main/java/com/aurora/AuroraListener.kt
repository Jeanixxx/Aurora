package com.aurora

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

/**
 * Envía cada notificación al hub y, mientras está conectado, mantiene abierto GET /commands (la orden llega al instante):
 * ejecuta respuestas ya CONFIRMADAS por el usuario (y reporta el resultado real) y muestra recordatorios.
 */
class AuroraListener : NotificationListenerService() {
    private val generation = AtomicInteger(0)
    @Volatile private var needSync = true
    private val ledger = CommandLedger()   // acuse de órdenes: lo perdido se reenvía y lo repetido no se hace dos veces

    companion object {
        const val SYNC_MILLIS = 60_000L
        const val WAIT_SECONDS = 20
    }

    private fun sync() {
        val bar = try { activeNotifications } catch (e: Exception) { null } ?: return
        val items = JSONArray()
        // de la más vieja a la más nueva: así también se puede responder a lo que llegó antes de conectarse
        bar.sortedBy { it.postTime }.mapNotNull { sbn -> item(sbn)?.also { ReplyExecutor.remember(sbn) } }
            .takeLast(300).forEach { items.put(it) }
        val body = JSONObject().put("items", items).put("muted", JSONArray(ReadApps.muted(applicationContext)))
        if (HubClient.call("POST", "/notifications/sync", body.toString()).ok) needSync = false
    }

    override fun onListenerConnected() {
        HubClient.load(applicationContext)
        val mine = generation.incrementAndGet()   // un solo ciclo vivo aunque Android reconecte el servicio
        needSync = true   // al conectar: mandar todo lo que YA está en la barra, no solo lo que llegue después
        Thread {
            var lastSync = 0L
            while (generation.get() == mine) {
                var rest = 3000L
                try {
                    // sin contraseña guardada no hay nada que consultar (evita llenar el hub de 401)
                    if (HubClient.token.isNotEmpty()) {
                        val asked = System.currentTimeMillis()
                        // ack: lo que sí llegó en la vuelta anterior (un hub anterior a 0.25 ignora el parámetro)
                        val r = HubClient.call("GET", "/commands?wait=$WAIT_SECONDS&ack=${ledger.ack}", readTimeout = (WAIT_SECONDS + 10) * 1000)
                        if (r.ok) {
                            handle(r.body)
                            // el hub esperó (o trajo algo): se vuelve a preguntar enseguida. Un hub anterior contesta
                            // vacío de inmediato y entonces se deja el descanso, para no preguntar sin parar
                            if (r.body.trim() != "[]" || System.currentTimeMillis() - asked > 2000) rest = 100L
                        }
                        // cada minuto (o si algo no llegó) el hub recibe la barra completa, y se ponen las alarmas que vienen
                        if (r.ok && (needSync || System.currentTimeMillis() - lastSync > SYNC_MILLIS)) {
                            lastSync = System.currentTimeMillis()
                            sync()
                            PhoneAlarms.sync(applicationContext)
                        }
                    }
                } catch (e: Exception) {
                    // una orden mal formada no debe matar el ciclo que entrega respuestas y recordatorios
                }
                Thread.sleep(rest)
            }
        }.start()
    }

    override fun onListenerDisconnected() {
        generation.incrementAndGet()
    }

    private fun handle(body: String) {
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return
        val orders = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        val fresh = ledger.receive(orders.map { it.optString("id") })
        for (c in orders) {
            val id = c.optString("id")
            if (id.isNotEmpty() && id !in fresh) continue   // reenviada por el hub: ya se hizo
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
            // «apaga el modo coche»; si no estaba encendido no hay servicio que detener (y arrancarlo desde aquí fallaría)
            "car_off" -> {
                val on = CarVoiceService.running
                if (on) CarVoiceService.stop(ctx)
                true to (if (on) "ok" else "ok, el modo coche ya estaba apagado")
            }
            "idea" -> EurekaWriter.capture(ctx, c.getString("id"), c.getString("text"))   // ya confirmada por el usuario en el hub
            "agenda" -> CalendarReader.read(ctx, c.optInt("days", 1))
            "abaco" -> AbacoReader.read(ctx)   // solo lectura de la copia que Ábaco comparte
            // ya confirmadas por el usuario en el hub; Ábaco vuelve a validar y responde qué pasó
            "abaco_add" -> AbacoWriter.add(ctx, c.getString("id"), c.getJSONObject("request"))
            "abaco_undo" -> AbacoWriter.undo(ctx, c.getString("id"))
            // 0.26: apps propias como herramientas (Filament Studio); lo que cambia algo ya lo confirmó el usuario en el hub
            "app_tools" -> AppLinks.tools(ctx, c.getString("app"))
            "app_run" -> AppLinks.run(ctx, c.getString("app"), c.getString("id"), c.getString("tool"), c.optJSONObject("args") ?: org.json.JSONObject())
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

    /** La notificación como la ve el hub, o null si no es para ti (música, descargas, apps sin texto…). */
    private fun item(sbn: StatusBarNotification): JSONObject? {
        if (sbn.packageName == packageName) return null
        ReadApps.noticed(applicationContext, sbn.packageName)
        if (sbn.packageName in ReadApps.muted(applicationContext)) return null   // nunca sale del teléfono
        val n = sbn.notification
        val extras = n.extras
        val chat = ReplyExecutor.chatOf(extras)
        val text = NotificationText.build(chat, messages(extras), lines(extras), extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        // sin música que suena, descargas ni apps sin texto visible: solo lo que de verdad es para ti
        if (!NotificationFilter.keep(n.category, sbn.isOngoing, n.flags and Notification.FLAG_GROUP_SUMMARY != 0, text != null)) return null
        return JSONObject()
            .put("app", sbn.packageName)
            .put("chat", chat)
            .put("text", text ?: JSONObject.NULL)
            .put("key", sbn.key)
            // la hora en que llegó de verdad, no la hora en que Aurora la mandó
            .put("ts", LocalDateTime.ofInstant(Instant.ofEpochMilli(sbn.postTime), ZoneId.systemDefault()).withNano(0).toString())
    }

    /** Los mensajes de una conversación (WhatsApp, Telegram, SMS…), del más viejo al más nuevo. */
    private fun messages(extras: Bundle): List<Pair<String?, String>> {
        val arr = extras.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return emptyList()
        return arr.mapNotNull { p ->
            val b = p as? Bundle ?: return@mapNotNull null
            val text = b.getCharSequence("text")?.toString() ?: return@mapNotNull null
            val sender = b.getCharSequence("sender")?.toString()
                ?: if (android.os.Build.VERSION.SDK_INT >= 28) runCatching {
                    @Suppress("DEPRECATION") (b.get("sender_person") as? android.app.Person)?.name?.toString()
                }.getOrNull() else null
            sender to text
        }
    }

    private fun lines(extras: Bundle): List<String> =
        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() }.orEmpty()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val body = item(sbn) ?: return
        ReplyExecutor.remember(sbn)
        if (HubClient.token.isEmpty()) { needSync = true; return }   // sin contraseña cada envío sería un 401 y el hub bloquearía el teléfono
        Thread { if (!HubClient.call("POST", "/notifications", body.toString()).ok) needSync = true }.start()   // si no llegó, la próxima sincronización la recupera
    }

    /** La abriste o la quitaste: para Aurora pasa a «ya vista» (no se borra: «¿qué me escribieron hoy?» la encuentra). */
    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || HubClient.token.isEmpty()) return
        Thread { if (!HubClient.call("POST", "/notifications/seen", JSONObject().put("key", sbn.key).toString()).ok) needSync = true }.start()
    }
}
