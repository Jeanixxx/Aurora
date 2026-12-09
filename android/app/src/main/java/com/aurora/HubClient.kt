package com.aurora

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import java.net.HttpURLConnection
import java.net.URL

data class Resp(val ok: Boolean, val body: String, val code: Int)

/** Cliente mínimo del hub. La URL y la contraseña se guardan en el teléfono. */
object HubClient {
    var base = "http://desktop-kjg0e0q:8765"   // nombre Tailscale del hub; se puede cambiar en la app
    var token = ""                              // mismo valor que AURORA_TOKEN del hub

    /** La contraseña se guarda cifrada con una llave que vive en el Keystore de Android y no sale del teléfono. */
    private val cipher = TokenCipher {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build())
            }.generateKey()
    }
    private const val KEY_ALIAS = "aurora_token"

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE)
        base = p.getString("base", base) ?: base
        val enc = p.getString("token_enc", null)
        val legacy = p.getString("token", null)          // versiones anteriores la guardaban sin cifrar
        token = when {
            enc != null -> cipher.decrypt(enc).orEmpty()  // llave perdida o dato alterado: se pide de nuevo
            legacy != null -> { save(ctx, base, legacy); legacy }
            else -> token
        }
    }

    fun save(ctx: Context, newBase: String, newToken: String) {
        val e = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE).edit().putString("base", newBase)
        val sealed = runCatching { cipher.encrypt(newToken) }.getOrNull()
        if (sealed != null) e.putString("token_enc", sealed).remove("token") else e.putString("token", newToken)  // sin Keystore, nunca se pierde
        e.apply()
        base = newBase
        token = newToken
    }

    /** Llamada bloqueante: usar fuera del hilo principal. */
    fun call(method: String, path: String, json: String? = null): Resp = HubUrlPolicy.problem(base)?.let { Resp(false, it, -1) } ?: try {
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

    /**
     * Llamada que entrega el cuerpo línea por línea (JSON por línea) según llega. Bloqueante, fuera del hilo principal.
     * Devuelve el código de respuesta; en error, el cuerpo completo llega como una sola línea.
     */
    fun callLines(path: String, json: String, onLine: (String) -> Unit): Resp = HubUrlPolicy.problem(base)?.let { Resp(false, it, -1) } ?: try {
        val c = URL(base + path).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 5000
        c.readTimeout = 120000
        c.setRequestProperty("Authorization", "Bearer $token")
        c.setRequestProperty("Content-Type", "application/json")
        c.doOutput = true
        c.outputStream.use { it.write(json.toByteArray()) }
        val code = c.responseCode
        val body = StringBuilder()
        (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { r ->
            r.forEachLine { l -> if (l.isNotBlank()) { body.append(l); if (code < 400) onLine(l) } }
        }
        c.disconnect()
        Resp(code in 200..299, body.toString(), code)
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
        r.code == -1 -> r.body
        r.code == 401 -> "La contraseña no coincide con la del hub. Revísala en ajustes."
        r.code == 0 -> "No llego al hub. ¿Está encendido y Tailscale activo?"
        else -> "El hub respondió con un error (${r.code})."
    }
}
