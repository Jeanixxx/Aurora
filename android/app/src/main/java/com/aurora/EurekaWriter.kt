package com.aurora

import android.content.Context
import android.net.Uri
import android.os.Bundle

/** Guarda una idea en la bandeja de Eureka (su app de mapas). Devuelve (éxito, mensaje de Eureka). Solo corre tras el «sí». */
object EurekaWriter {
    private val authority = Uri.parse("content://mx.eureka.app.capture")
    private const val VERSION = 1

    /** [requestId]: el mismo id al reintentar no duplica la idea. */
    fun capture(ctx: Context, requestId: String, text: String): Pair<Boolean, String> {
        if (runCatching { ctx.packageManager.getPackageInfo(EurekaTrust.PACKAGE, 0) }.isFailure) return false to "Eureka no está instalada"
        return try {
            val extras = Bundle().apply { putInt("v", VERSION); putString("text", text) }
            val r = ctx.contentResolver.call(authority, "capture", requestId.take(100), extras)
                ?: return false to "Eureka no respondió"
            val message = r.getString("message").orEmpty()
            if (r.getBoolean("ok", false)) true to "ok" else false to message.ifBlank { "Eureka no está disponible" }
        } catch (e: Exception) {
            false to "Eureka no está disponible"
        }
    }
}
