package com.aurora

import org.json.JSONObject
import java.util.Locale

/** El dinero de Hoy, de la copia que comparte Ábaco (0.26). Lógica pura: se prueba en la JVM. */
object TodayCards {
    /** La tarjeta de arriba: («Disponible $3,258.00», «Efectivo $2,160.00 · Débito $1,098.15») de la copia de Ábaco. */
    fun money(json: String?): Pair<String, String>? {
        val o = json?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val t = o.optJSONObject("totals") ?: return null
        if (!t.has("available")) return null
        val accounts = o.optJSONArray("accounts")
        val detail = (0 until (accounts?.length() ?: 0)).mapNotNull { accounts?.optJSONObject(it) }
            .filter { it.has("name") && it.has("balance") }.take(3)
            .joinToString(" · ") { "${it.optString("name")} ${cash(it.optDouble("balance"))}" }
        return "Disponible ${cash(t.optDouble("available"))}" to detail
    }

    fun cash(v: Double): String = (if (v < 0) "-$" else "$") + String.format(Locale.US, "%,.2f", kotlin.math.abs(v))

    /** 0.27: el mosaico del dinero: («$3,258.00», «Efectivo $2,160.00 · Débito $1,098.15») o null sin copia de Ábaco. */
    fun moneyTile(json: String?): Pair<String, String>? = money(json)?.let { (main, detail) -> main.removePrefix("Disponible ").trim() to detail }
}
