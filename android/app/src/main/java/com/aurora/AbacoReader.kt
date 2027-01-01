package com.aurora

import android.content.Context
import android.net.Uri

/** Lee la copia de solo lectura que Ábaco comparte con Aurora (si la persona la activó en Ábaco). */
object AbacoReader {
    private val URI = Uri.parse("content://mx.abaco.app.aurora/snapshot")

    /** (ok, copia en JSON) o (false, motivo). No modifica nada en Ábaco. */
    fun read(ctx: Context): Pair<Boolean, String> {
        AppLinks.desconfia(ctx, AppLinks.KNOWN.getValue("abaco"))?.let { return AbacoSnapshot.interpret(null, null) }   // no es ella: como si no estuviera
        var enabled: Int? = null
        var json: String? = null
        runCatching {
            ctx.contentResolver.query(URI, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    enabled = c.getInt(c.getColumnIndexOrThrow("enabled"))
                    json = c.getString(c.getColumnIndexOrThrow("json"))
                }
            }
        }
        return AbacoSnapshot.interpret(enabled, json)
    }
}
