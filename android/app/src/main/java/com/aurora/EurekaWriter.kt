package com.aurora

import android.content.Context
import android.net.Uri
import android.os.Bundle
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Guarda una idea en la bandeja de Eureka (su app de mapas). Devuelve (éxito, mensaje de Eureka). Solo corre tras el «sí». */
object EurekaWriter {
    private val authority = Uri.parse("content://mx.eureka.app.capture")
    private const val VERSION = 1
    private val pool = Executors.newCachedThreadPool()

    /** [requestId]: el mismo id al reintentar no duplica la idea. */
    fun capture(ctx: Context, requestId: String, text: String): Pair<Boolean, String> {
        when (EurekaIdentity.provider(ctx)) {
            EurekaIdentity.Verdict.NO_FINGERPRINT -> return false to "Aurora aún no tiene configurada la huella de Eureka, así que no le confío tus ideas"
            EurekaIdentity.Verdict.NOT_EUREKA -> return false to "Eureka no está instalada"
            EurekaIdentity.Verdict.TRUSTED -> Unit
        }
        return try {
            val extras = Bundle().apply { putInt("v", VERSION); putString("text", text) }
            // con tiempo límite: si Eureka se cuelga, las demás órdenes del teléfono no se quedan esperando
            val r = pool.submit<Bundle?> { ctx.contentResolver.call(authority, "capture", requestId.take(100), extras) }
                .get(10, TimeUnit.SECONDS) ?: return false to "Eureka no respondió"
            if (r.getBoolean("ok", false)) true to "ok" else false to r.getString("message").orEmpty().ifBlank { "Eureka no está disponible" }
        } catch (e: Exception) {
            false to "Eureka no está disponible"
        }
    }
}
