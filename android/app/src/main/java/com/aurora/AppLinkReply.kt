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

    /**
     * 0.35.2: la app se cerró o falló a media orden. Si era un cambio, pudo alcanzar a hacerlo: se dice «no sé si quedó», que el hub
     * entiende como «sin confirmar» (outbox.sin_certeza) y no como un «no», para no repetirlo.
     */
    fun sinRespuesta(name: String, method: String, e: Exception): String =
        "$name no respondió (${e.javaClass.simpleName})" + if (method == "tools") "." else " y no sé si quedó hecho."

    /** «tools» devuelve el catálogo tal cual (el hub lo revisa); «run» devuelve el mensaje de la app o su error. */
    fun interpret(name: String, method: String, raw: String?): Pair<Boolean, String> {
        raw ?: return false to "$name no respondió; ¿está actualizada?"
        val r = runCatching { JSONObject(raw) }.getOrNull() ?: return false to "$name respondió algo que no entiendo."
        if (!r.optBoolean("ok")) {
            val e = r.optString("error", "$name no lo aceptó.")
            // 0.35: una versión de antes del contrato («No sé hacer «tools».»): se dice qué hacer, no el error de adentro
            return false to if (e.startsWith("No sé hacer «$method»")) "Esta versión de $name todavía no se conecta así con Aurora: actualiza $name." else e
        }
        return if (method == "tools") true to JSONObject().put("tools", r.optJSONArray("tools") ?: JSONArray()).toString()
        else true to r.optString("message", "Hecho en $name.")
    }
}
