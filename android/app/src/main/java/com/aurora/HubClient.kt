package com.aurora

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL

data class Resp(val ok: Boolean, val body: String, val code: Int)

/** Cliente mínimo del hub. La URL y la contraseña se guardan en el teléfono. */
object HubClient {
    var base = "http://desktop-kjg0e0q:8765"   // nombre Tailscale del hub; se puede cambiar en la app
    var token = ""                              // mismo valor que AURORA_TOKEN del hub

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE)
        base = p.getString("base", base) ?: base
        token = p.getString("token", token) ?: token
    }

    fun save(ctx: Context, newBase: String, newToken: String) {
        ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE).edit()
            .putString("base", newBase).putString("token", newToken).apply()
        base = newBase
        token = newToken
    }

    /** Llamada bloqueante: usar fuera del hilo principal. */
    fun call(method: String, path: String, json: String? = null): Resp = try {
        val c = URL(base + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 5000
        c.readTimeout = 120000
        c.setRequestProperty("Authorization", "Bearer $token")
        if (json != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(json.toByteArray()) }
        }
        val code = c.responseCode
        val body = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        c.disconnect()
        Resp(code in 200..299, body, code)
    } catch (e: Exception) {
        Resp(false, e.message ?: "sin conexión", 0)
    }

    fun request(method: String, path: String, json: String? = null, done: (Resp) -> Unit = {}) {
        Thread { done(call(method, path, json)) }.start()
    }

    fun post(path: String, json: String, done: (Resp) -> Unit = {}) = request("POST", path, json, done)
    fun get(path: String, done: (Resp) -> Unit) = request("GET", path, null, done)

    /** Texto para personas, nunca un volcado técnico. */
    fun explain(r: Resp): String = when {
        r.ok -> r.body
        r.code == 401 -> "La contraseña no coincide con la del hub. Revísala en ajustes."
        r.code == 0 -> "No llego al hub. ¿Está encendido y Tailscale activo?"
        else -> "El hub respondió con un error (${r.code})."
    }
}
