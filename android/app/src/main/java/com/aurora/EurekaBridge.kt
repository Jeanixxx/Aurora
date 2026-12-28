package com.aurora

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import org.json.JSONObject

/**
 * Hablar con Eureka: ella manda un mapa y una pregunta, Aurora contesta con texto y, si puede, una propuesta que la
 * persona decide aplicar o no. Solo habla con la app Eureka verdadera (paquete + huella del certificado). Todo lo del
 * mapa es dato; aquí no se ejecuta nada y la respuesta se guarda solo diez minutos, para RECOVER.
 * 0.34: también pide acomodar ideas sueltas (SORT, con «ask» en JSON); la respuesta trae «moves», o no lo trae si el hub
 * no pudo, y entonces Eureka las acomoda sola por parecido.
 */
class EurekaBridge : Service() {
    companion object {
        const val ACTION = "com.aurora.EUREKA_BRIDGE"
        const val ASK = 1
        const val ANSWER = 2
        const val RECOVER = 3
        const val SORT = 4
        private const val VERSION = 1
        private const val KEEP_MS = 10 * 60 * 1000L
        private const val MAX_HOOD_BYTES = 64 * 1024 - 4 * 1024   // lo que deja el resto del pedido bajo los 64 KB del hub
        private const val MAX_ANSWERS = 20
        private const val HUB_WAIT_MS = 35_000   // Eureka se rinde a los 45 s: contestar antes, aunque sea con un error

        private class Answer(val text: String, val proposal: String?, val moves: String?, val at: Long)

        // del proceso, no del servicio: Android destruye el servicio cuando Eureka se desconecta, y RECOVER llega a otro
        private val answers = object : LinkedHashMap<String, Answer>() {
            override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Answer>) = size > MAX_ANSWERS
        }
        private val waiting = HashMap<String, MutableList<Messenger>>()   // pedidos en curso → a quién avisar al terminar
    }

    private lateinit var thread: HandlerThread
    private lateinit var messenger: Messenger

    override fun onCreate() {
        super.onCreate()
        HubClient.load(this)
        thread = HandlerThread("eureka-bridge").also { it.start() }
        messenger = Messenger(object : Handler(thread.looper) {
            override fun handleMessage(msg: Message) = onMessage(msg)
        })
    }

    override fun onDestroy() { thread.quitSafely(); super.onDestroy() }

    override fun onBind(intent: Intent?): IBinder? = if (intent?.action == ACTION) messenger.binder else null

    private fun onMessage(msg: Message) {
        val reply = msg.replyTo ?: return
        val data = msg.data ?: return
        val id = data.getString("requestId")?.takeIf { it.isNotEmpty() && it.length <= 100 } ?: return
        when (EurekaIdentity.caller(this, msg.sendingUid)) {
            EurekaIdentity.Verdict.NOT_EUREKA -> return   // sin respuesta: a quien no es Eureka no se le dice ni que existo
            // es el paquete de Eureka, pero falta la huella para comprobarlo: se le dice por qué, sin tocar el hub
            EurekaIdentity.Verdict.NO_FINGERPRINT -> { send(listOf(reply), id, "Aurora aún no tiene configurada la huella de Eureka.", null); return }
            EurekaIdentity.Verdict.TRUSTED -> Unit
        }
        val ready = synchronized(answers) { answers[id]?.takeIf { System.currentTimeMillis() - it.at < KEEP_MS } }
        if (ready != null) { send(listOf(reply), id, ready.text, ready.proposal, ready.moves); return }
        synchronized(answers) {
            // ya se está pensando (un reintento o un RECOVER a tiempo): se le avisa también, sin otra llamada al hub
            waiting[id]?.let { it.add(reply); return }
            if (msg.what != ASK && msg.what != SORT) return
            waiting[id] = mutableListOf(reply)
        }
        if (msg.what == SORT) sort(id, data) else ask(id, data)
    }

    private fun sort(id: String, data: Bundle) {
        val ask = data.getString("ask").orEmpty()
        val problem = when {
            HubClient.token.isEmpty() -> "Aurora no tiene el hub configurado."
            ask.toByteArray(Charsets.UTF_8).size > MAX_HOOD_BYTES -> "Son demasiadas ideas para consultarlas juntas."
            else -> null
        }
        if (problem != null) { finish(id, problem, null); return }
        Thread {
            val r = HubClient.call("POST", "/eureka/sort", ask, readTimeout = HUB_WAIT_MS)
            val moves = if (r.ok) runCatching { JSONObject(r.body).getJSONArray("moves") }.getOrNull() else null
            finish(id, if (moves != null) "" else "No pude acomodar las ideas ahora.", null, moves?.let { JSONObject().put("moves", it).toString() })
        }.start()
    }

    private fun ask(id: String, data: Bundle) {
        val hood = data.getString("neighborhood").orEmpty()
        val problem = when {
            HubClient.token.isEmpty() -> "Aurora no tiene el hub configurado."
            hood.toByteArray(Charsets.UTF_8).size > MAX_HOOD_BYTES -> "El mapa es demasiado grande para consultarlo."
            else -> null
        }
        if (problem != null) { finish(id, problem, null); return }
        val body = JSONObject().put("requestId", id).put("mapId", data.getString("mapId").orEmpty().take(100))
            .put("message", data.getString("message").orEmpty().take(2000))
            .put("neighborhood", runCatching { JSONObject(hood) }.getOrDefault(JSONObject()))
        Thread {
            val r = HubClient.call("POST", "/eureka/propose", body.toString(), readTimeout = HUB_WAIT_MS)
            val o = if (r.ok) runCatching { JSONObject(r.body) }.getOrNull() else null
            val text = when {
                o != null -> o.optString("text").ifBlank { "No tengo una sugerencia por ahora." }
                r.code <= 0 -> "No pude hablar con el hub. Intenta de nuevo."
                else -> "No pude pensar una sugerencia ahora. Intenta de nuevo."
            }.take(2000)
            finish(id, text, o?.optJSONObject("proposal")?.toString())
        }.start()
    }

    private fun finish(id: String, text: String, proposal: String?, moves: String? = null) {
        val who = synchronized(answers) {
            answers[id] = Answer(text, proposal, moves, System.currentTimeMillis())
            waiting.remove(id).orEmpty()
        }
        send(who, id, text, proposal, moves)
    }

    private fun send(to: List<Messenger>, id: String, text: String, proposal: String?, moves: String? = null) = to.forEach { m ->
        val msg = Message.obtain(null, ANSWER).apply {
            data = Bundle().apply {
                putInt("v", VERSION); putString("requestId", id); putString("text", text)
                if (proposal != null) putString("proposal", proposal)
                if (moves != null) putString("moves", moves)
            }
        }
        runCatching { m.send(msg) }   // Eureka pudo haberse ido: lo recogerá con RECOVER
    }
}
