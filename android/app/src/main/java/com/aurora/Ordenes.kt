package com.aurora

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 0.30: las órdenes del hub, venga de donde venga la vuelta: la espera abierta de [AuroraListener] o el timbre de ntfy
 * ([TimbreService]). El acuse ([CommandLedger]) es uno solo para las dos: si una orden llega por los dos caminos, se hace
 * una sola vez. Lo de adentro es lo mismo que hacía AuroraListener hasta la 0.29.
 */
object Ordenes {
    private val ledger = CommandLedger()   // acuse de órdenes: lo perdido se reenvía y lo repetido no se hace dos veces
    @Volatile private var pidiendo = false

    /** Los ids de la última vuelta recibida, para mandarlos en la siguiente. */
    val ack: String get() = synchronized(ledger) { ledger.ack }

    /** Dónde se recogen. 0.35: dice si va en modo coche, para que el hub no le salga con pendientes mientras maneja. */
    fun ruta(espera: Int, coche: Boolean = CarVoiceService.running) = "/commands?wait=$espera&ack=$ack&coche=$coche"

    /** El timbre sonó: una vuelta corta a GET /commands, sin esperar. Si ya hay una en camino, no se pide otra. */
    fun ahora(ctx: Context) {
        if (pidiendo) return
        pidiendo = true
        Thread {
            try {
                HubClient.load(ctx)
                if (HubClient.token.isNotEmpty()) {
                    val r = HubClient.call("GET", ruta(0), readTimeout = 15_000)
                    if (r.ok) handle(ctx, r.body)
                }
            } catch (e: Exception) {
                // la espera abierta de siempre la recoge después
            } finally {
                pidiendo = false
            }
        }.start()
    }

    fun handle(ctx: Context, body: String) {
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return
        val orders = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        val fresh = synchronized(ledger) { ledger.receive(orders.map { it.optString("id") }) }
        for (c in orders) {
            val id = c.optString("id")
            if (id.isNotEmpty() && id !in fresh) continue   // reenviada por el hub: ya se hizo
            try { execute(ctx, c) } catch (e: Exception) {
                val id = c.optString("id")
                if (id.isNotEmpty()) report(id, false, "la orden llegó incompleta: ${e.message}")
            }
        }
    }

    private fun report(id: String, ok: Boolean, detail: String) {
        HubClient.post("/results", JSONObject().put("id", id).put("ok", ok).put("detail", detail).toString())
    }

    /** 0.35: lo que tarda en comprobarse va en su propio hilo: mientras, las demás órdenes siguen llegando. */
    private fun execute(ctx: Context, c: JSONObject) {
        if (c.optString("type") !in LENTAS) return cumple(ctx, c)
        Thread {
            try { cumple(ctx, c) } catch (e: Exception) { report(c.optString("id"), false, "la orden llegó incompleta: ${e.message}") }
        }.start()
    }

    private val LENTAS = setOf("music", "media")

    private fun cumple(ctx: Context, c: JSONObject) {
        // 0.35: las que necesitan la pantalla pueden desbloquear con sus audífonos y vuelven a bloquear; las demás pasan de largo
        val result = Desbloqueo.con(ctx, c.optString("type")) { hacer(ctx, c) ?: CALLADA }
        if (result === CALLADA) return
        report(c.getString("id"), result.first, result.second)
        if (result.first) Gasto.hecha(c.optString("type"), c.optString("app"))   // lo anotado en Ábaco cambia cuánto se puede gastar hoy
    }

    /** Convierte «avísame al terminar» en una respuesta, con tope. */
    private fun espera(pide: ((Pair<Boolean, String>) -> Unit) -> Unit): Pair<Boolean, String> {
        val t = java.util.concurrent.CompletableFuture<Pair<Boolean, String>>()
        pide { t.complete(it) }
        return try { t.get(30, java.util.concurrent.TimeUnit.SECONDS) } catch (e: Exception) { false to "el reproductor no contestó" }
    }

    private val CALLADA = true to ""   // la orden no espera acuse

    /** Hace la orden: (ok, detalle), o null si no espera acuse. */
    private fun hacer(ctx: Context, c: JSONObject): Pair<Boolean, String>? {
        val result: Pair<Boolean, String> = when (c.optString("type")) {
            "reply" -> ReplyExecutor.reply(ctx, c.getString("chat"), c.getString("text"), c.optString("app"))
            // 0.35: qué chats se pueden contestar ahora mismo, para que el hub proponga el nombre exacto
            "chats" -> true to ReplyExecutor.chats(ctx)
            "event" -> CalendarWriter.add(ctx, c.getString("title"), c.getString("start"), c.getString("end")).also {
                if (it.first) { CalendarReader.forget(); MainActivity.citasNuevas?.invoke() }   // 0.35: la cita se ve al momento
            }
            "navigate" -> PhoneActions.navigate(ctx, c.getString("destination"))
            "call" -> PhoneActions.call(ctx, c.getString("contact"))
            // 0.35: tardan (hasta 15 s, mientras se comprueba que suene); se espera aquí para que el teléfono no se vuelva a bloquear a medias
            "music" -> espera { MusicaTelefono.pon(ctx, c.getString("query"), c.optString("app", "spotify"), it) }
            "open_app" -> PhoneActions.openApp(ctx, c.getString("name"))
            "media" -> espera { MusicaTelefono.boton(ctx, c.getString("action"), it) }
            // 0.31: un ajuste del teléfono con Shizuku (lista cerrada en AjustesTelefono; lo que corta la red ya se preguntó)
            "ajuste" -> ShizukuPuente.aplicar(ctx, c.getString("ajuste"), c.optString("valor"))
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
            // 0.26: apps propias como herramientas (Filament Studio, JeanLauncher); lo que cambia algo ya lo confirmó el usuario en el hub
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
                return null   // un recordatorio no espera acuse
            }
            // hub más nuevo que la app: se dice en vez de callar, para que el hub no espere en vano
            else -> false to "esta versión de Aurora no sabe hacer «${c.optString("type")}»; actualiza la app"
        }
        return result
    }
}
