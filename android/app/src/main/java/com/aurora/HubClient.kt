package com.aurora

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

/** [noLlego]: con código 0, el pedido no alcanzó a llegar al hub (0.35): lo que se pueda se hace en el teléfono ([SinPc]). */
data class Resp(val ok: Boolean, val body: String, val code: Int, val noLlego: Boolean = false)

/** Cliente mínimo del hub. La URL y la contraseña se guardan en el teléfono. */
object HubClient {
    var base = "http://desktop-kjg0e0q:8765"   // nombre Tailscale del hub; se puede cambiar en la app
    var token = ""                              // mismo valor que AURORA_TOKEN del hub

    /** 0.35: ¿la PC contesta? */
    val viva = PcViva()

    private fun sinLlegar(sent: Boolean, e: Exception): Resp {
        val no = PcViva.noSalio(sent, e)
        if (no) viva.noLlego()
        return Resp(false, e.message ?: "sin conexión", 0, no)
    }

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
        val legacy = p.getString("token", null)          // sin cifrar: versiones anteriores, o un teléfono cuyo Keystore falló
        token = when {
            enc != null -> cipher.decrypt(enc) ?: legacy.orEmpty()  // llave perdida o dato alterado: la copia simple, o se pide de nuevo
            legacy != null -> { save(ctx, base, legacy); legacy }
            else -> token
        }
    }

    fun save(ctx: Context, typedBase: String, newToken: String) {
        val newBase = HubUrlPolicy.normalize(typedBase)
        val e = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE).edit().putString("base", newBase)
        val sealed = runCatching { cipher.encrypt(newToken) }.getOrNull()
        // sin Keystore se guarda simple y se borra la cifrada vieja: si no, al reiniciar ganaría la contraseña anterior
        if (sealed != null) e.putString("token_enc", sealed).remove("token") else e.putString("token", newToken).remove("token_enc")
        e.apply()
        base = newBase
        token = newToken
    }

    /** Conexión ya autorizada por la política de direcciones; null + motivo si no se debe usar esta dirección. */
    private fun open(method: String, path: String): Pair<HttpURLConnection?, String?> {
        HubUrlPolicy.problem(base)?.let { return null to it }
        HubUrlPolicy.resolvedProblem(base) { h -> InetAddress.getAllByName(h).mapNotNull { it.hostAddress } }?.let { return null to it }
        val c = URL(base + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 5000
        c.readTimeout = 120000
        c.setRequestProperty("Authorization", "Bearer $token")
        return c to null
    }

    /**
     * Un pedido que no alcanzó a salir del teléfono (la red se cayó al conectar) se reintenta una vez: el hub nunca lo
     * recibió, así que no se puede hacer dos veces. Si ya salió, no se repite (podría crear dos recordatorios).
     */
    private const val RETRY_AFTER_MS = 1500L

    private inline fun once(attempt: (sent: BooleanArray) -> Resp): Resp {
        val sent = BooleanArray(1)
        val first = attempt(sent)
        if (first.code != 0 || sent[0]) return first
        Thread.sleep(RETRY_AFTER_MS)
        return attempt(BooleanArray(1))
    }

    /** Llamada bloqueante: usar fuera del hilo principal. */
    fun call(method: String, path: String, json: String? = null, readTimeout: Int = 120000): Resp =
        once { sent -> callOnce(method, path, json, readTimeout, sent) }

    private fun callOnce(method: String, path: String, json: String?, readTimeout: Int, sent: BooleanArray): Resp {
        var c: HttpURLConnection? = null
        return try {
            val (conn, why) = open(method, path)
            c = conn ?: return Resp(false, why.orEmpty(), -1)
            conn.readTimeout = readTimeout
            if (json != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(json.toByteArray()) }
            }
            sent[0] = true
            val code = conn.responseCode
            viva.contesto()
            val body = (if (code < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            Resp(code in 200..299, body, code)
        } catch (e: Exception) {
            sinLlegar(sent[0], e)
        } finally {
            c?.disconnect()
        }
    }

    /**
     * Llamada que entrega el cuerpo línea por línea (JSON por línea) según llega. Bloqueante, fuera del hilo principal.
     * Devuelve el código de respuesta; en error, el cuerpo completo llega como una sola línea. Si el hub ya respondió
     * y la respuesta se corta a medias, el código es [CUT] (el hub sí recibió el pedido), no 0 («no llego al hub»).
     */
    fun callLines(path: String, json: String, onLine: (String) -> Unit): Resp = once { sent -> callLinesOnce(path, json, onLine, sent) }

    private fun callLinesOnce(path: String, json: String, onLine: (String) -> Unit, sent: BooleanArray): Resp {
        var c: HttpURLConnection? = null
        var code = 0
        val body = StringBuilder()
        return try {
            val (conn, why) = open("POST", path)
            c = conn ?: return Resp(false, why.orEmpty(), -1)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true
            conn.outputStream.use { it.write(json.toByteArray()) }
            sent[0] = true
            code = conn.responseCode
            viva.contesto()
            (if (code < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { r ->
                r.forEachLine { l -> if (l.isNotBlank()) { body.append(l); if (code < 400) onLine(l) } }
            }
            Resp(code in 200..299, body.toString(), code)
        } catch (e: Exception) {
            if (code in 200..299) Resp(false, body.toString(), CUT) else sinLlegar(sent[0] || code > 0, e)
        } finally {
            c?.disconnect()
        }
    }

    const val CUT = -2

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
        r.code == 429 -> "Demasiados intentos con la contraseña equivocada. Espera un minuto."
        r.code == CUT -> "El hub recibió tu pedido, pero la respuesta se cortó a medias."
        r.code == 0 -> "No llego al hub. ¿Está encendido y Tailscale activo?"
        else -> "El hub respondió con un error (${r.code})."
    }
}
