package com.aurora

import org.json.JSONObject

/**
 * 0.25: un turno escrito en el chat, de ida y vuelta con el hub. Pide la respuesta en vivo (/utterance/stream) y entrega
 * cada frase en [ask]'s onSentence en cuanto llega; al final, [done] recibe el cierre con todo lo de /utterance
 * (reply, awaiting, confirm, show, ui). Un hub anterior sin esa ruta (404) responde por /utterance como antes.
 * Nada de pantallas aquí: las llamadas llegan desde un hilo de fondo y quien las recibe pasa al hilo principal.
 */
object ChatTurn {
    fun ask(body: String, onSentence: (String) -> Unit, done: (Resp, JSONObject?) -> Unit) {
        Thread {
            var closed: JSONObject? = null
            var streamed = false
            val r = HubClient.callLines("/utterance/stream", body) { line ->
                val o = runCatching { JSONObject(line) }.getOrNull() ?: return@callLines
                when {
                    o.has("s") -> o.optString("s").takeIf { it.isNotBlank() }?.let { streamed = true; onSentence(it) }
                    o.optBoolean("done", false) -> closed = o
                }
            }
            val end = closed
            when {
                end != null -> done(Resp(true, end.toString(), 200), end)
                r.code == 404 && !streamed -> legacy(body, done)
                // se cortó a media respuesta o el hub respondió con error: HubClient.explain lo vuelve legible
                r.code in 200..299 -> done(Resp(false, "", HubClient.CUT), null)
                else -> done(r.copy(ok = false), null)
            }
        }.start()
    }

    private fun legacy(body: String, done: (Resp, JSONObject?) -> Unit) {
        val r = HubClient.call("POST", "/utterance", body)
        done(r, if (r.ok) runCatching { JSONObject(r.body) }.getOrNull() else null)
    }
}
