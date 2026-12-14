package com.aurora

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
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
 * mapa es dato; aquí no se ejecuta nada y no se guarda más de diez minutos la respuesta.
 */
class EurekaBridge : Service() {
    companion object {
        const val ACTION = "com.aurora.EUREKA_BRIDGE"
        const val ASK = 1
        const val ANSWER = 2
        const val RECOVER = 3
        private const val VERSION = 1
        private const val KEEP_MS = 10 * 60 * 1000L
        private const val MAX_HOOD = 64 * 1024
        private const val MAX_ANSWERS = 20
    }

    private class Answer(val text: String, val proposal: String?, val at: Long)

    private val answers = object : LinkedHashMap<String, Answer>() {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Answer>) = size > MAX_ANSWERS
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
        if (!isEureka(msg.sendingUid)) return   // sin respuesta: a quien no es Eureka no se le dice ni que existo
        val reply = msg.replyTo ?: return
        val data = msg.data ?: return
        val id = data.getString("requestId")?.take(100) ?: return
        when (msg.what) {
            ASK -> ask(reply, id, data)
            RECOVER -> synchronized(answers) { answers[id]?.takeIf { System.currentTimeMillis() - it.at < KEEP_MS } }?.let { send(reply, id, it.text, it.proposal) }
        }
    }

    private fun ask(reply: Messenger, id: String, data: Bundle) {
        val hood = data.getString("neighborhood").orEmpty()
        if (HubClient.token.isEmpty() || hood.length > MAX_HOOD) {
            send(reply, id, if (hood.length > MAX_HOOD) "El mapa es demasiado grande para consultarlo." else "Aurora no tiene el hub configurado.", null)
            return
        }
        val body = JSONObject().put("requestId", id).put("mapId", data.getString("mapId").orEmpty())
            .put("message", data.getString("message").orEmpty()).put("neighborhood", runCatching { JSONObject(hood) }.getOrDefault(JSONObject()))
        HubClient.post("/eureka/propose", body.toString()) { r ->
            val o = if (r.ok) runCatching { JSONObject(r.body) }.getOrNull() else null
            val text = o?.optString("text").orEmpty().ifBlank { "No pude pensar una sugerencia ahora. Intenta de nuevo." }.take(2000)
            val proposal = o?.optJSONObject("proposal")?.toString()
            synchronized(answers) { answers[id] = Answer(text, proposal, System.currentTimeMillis()) }
            send(reply, id, text, proposal)
        }
    }

    private fun send(to: Messenger, id: String, text: String, proposal: String?) {
        val m = Message.obtain(null, ANSWER).apply {
            data = Bundle().apply { putInt("v", VERSION); putString("requestId", id); putString("text", text); if (proposal != null) putString("proposal", proposal) }
        }
        runCatching { to.send(m) }
    }

    /** El uid es de un solo paquete, ese paquete es Eureka y su certificado tiene la huella configurada. */
    private fun isEureka(uid: Int): Boolean {
        val pm = packageManager
        if (!EurekaTrust.isEurekaPackage(pm.getPackagesForUid(uid)?.toList())) return false
        val expected = runCatching { pm.getApplicationInfo(packageName, PackageManager.GET_META_DATA).metaData?.getString("eureka_sha256") }.getOrNull().orEmpty()
        return certificates(EurekaTrust.PACKAGE).let { it.size == 1 && EurekaTrust.matches(EurekaTrust.sha256(it[0]), expected) }
    }

    @Suppress("DEPRECATION")
    private fun certificates(pkg: String): List<ByteArray> = runCatching {
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            val info = packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            if (info == null || info.hasMultipleSigners()) emptyList() else info.signingCertificateHistory.take(1).map { it.toByteArray() }
        } else packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures.map { it.toByteArray() }
    }.getOrDefault(emptyList())
}
