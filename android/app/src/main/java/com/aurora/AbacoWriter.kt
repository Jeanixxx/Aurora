package com.aurora

import android.content.Context
import android.net.Uri
import android.os.Bundle
import org.json.JSONObject

/**
 * Anota en Ábaco (gasto o ingreso) o deshace lo último que Aurora anotó, SIN abrir Ábaco.
 * El hub solo manda esta orden después de que dijiste «sí». Ábaco valida todo otra vez
 * (cuenta, monto, que seas tú quien lo activó) y responde qué pasó; eso es lo que Aurora te dice.
 */
object AbacoWriter {
    private val URI = Uri.parse("content://mx.abaco.app.aurora")

    /** [requestId] = id de la orden del hub: si llega dos veces, Ábaco no anota dos veces. */
    fun add(ctx: Context, requestId: String, request: JSONObject): Pair<Boolean, String> =
        call(ctx, "add", requestId, request)

    fun undo(ctx: Context, requestId: String): Pair<Boolean, String> =
        call(ctx, "undo", requestId, JSONObject())

    private fun call(ctx: Context, method: String, requestId: String, request: JSONObject): Pair<Boolean, String> {
        AppLinks.desconfia(ctx, AppLinks.KNOWN.getValue("abaco"))?.let { return false to it }
        val out = try {
            ctx.contentResolver.call(URI, method, requestId, Bundle().apply { putString("json", request.toString()) })
        } catch (_: IllegalArgumentException) {
            return false to "Ábaco no está instalada o es una versión que aún no acepta anotaciones; actualízala."
        } catch (e: Exception) {
            return false to AppLinkReply.sinRespuesta("Ábaco", method, e)
        }
        val raw = out?.getString("result") ?: return false to "Ábaco no respondió; ¿está actualizada?"
        val r = runCatching { JSONObject(raw) }.getOrNull() ?: return false to "Ábaco respondió algo que no entiendo."
        return if (r.optBoolean("ok")) true to r.optString("message", "Anotado en Ábaco.")
        else false to r.optString("error", "Ábaco no lo aceptó.")
    }
}
