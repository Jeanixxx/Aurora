package com.aurora

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL

/** Cliente mínimo del hub. La URL y el token se guardan en el teléfono (SharedPreferences). */
object HubClient {
    var base = "http://desktop-kjg0e0q:8765"   // nombre Tailscale del hub; se puede cambiar en la app
    var token = ""                           // mismo valor que AURORA_TOKEN del hub

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE)
        base = p.getString("base", base) ?: base
        token = p.getString("token", token) ?: token
    }

    fun save(ctx: Context, newBase: String, newToken: String) {
        ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE).edit()
            .putString("base", newBase).putString("token", newToken).apply()
        base = newBase; token = newToken
    }

    /** Ejecuta la petición en un hilo y entrega el cuerpo (o el error) en `done`. */
    fun request(method: String, path: String, json: String? = null, done: (String) -> Unit = {}) = Thread {
        val result = runCatching {
            val c = URL(base + path).openConnection() as HttpURLConnection
            c.requestMethod = method
            c.connectTimeout = 5000; c.readTimeout = 30000
            c.setRequestProperty("Authorization", "Bearer $token")
            if (json != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(json.toByteArray()) }
            }
            val code = c.responseCode
            val body = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            c.disconnect()
            if (code < 400) body else "Error $code: $body"
        }.getOrElse { "Sin conexión con el hub: ${it.message}" }
        done(result)
    }.start()

    fun post(path: String, json: String, done: (String) -> Unit = {}) = request("POST", path, json, done)
    fun get(path: String, done: (String) -> Unit) = request("GET", path, null, done)
}
