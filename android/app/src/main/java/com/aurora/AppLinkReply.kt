package com.aurora

import org.json.JSONArray
import org.json.JSONObject

/** Qué contestó la app, en palabras para el hub. Sin Android (se prueba en la JVM). */
object AppLinkReply {
    /**
     * 0.28: por qué NO hablarle a la app, o null si es ella: dueña del proveedor y firmada con un solo certificado,
     * el esperado. [huellas] = las del firmante actual del dueño.
     */
    fun distrust(name: String, pkg: String, expected: String, owner: String?, huellas: List<String>): String? = when {
        owner == null -> "$name no está instalada o aún no se conecta con Aurora; actualízala."
        owner != pkg -> "Otra app ($owner) dice ser $name; no le hablo."
        huellas.size != 1 || !EurekaTrust.matches(huellas[0], expected) -> "La $name instalada no tiene la firma de siempre; no le hablo."
        else -> null
    }

    /** «tools» devuelve el catálogo tal cual (el hub lo revisa); «run» devuelve el mensaje de la app o su error. */
    fun interpret(name: String, method: String, raw: String?): Pair<Boolean, String> {
        raw ?: return false to "$name no respondió; ¿está actualizada?"
        val r = runCatching { JSONObject(raw) }.getOrNull() ?: return false to "$name respondió algo que no entiendo."
        if (!r.optBoolean("ok")) return false to r.optString("error", "$name no lo aceptó.")
        return if (method == "tools") true to JSONObject().put("tools", r.optJSONArray("tools") ?: JSONArray()).toString()
        else true to r.optString("message", "Hecho en $name.")
    }
}
