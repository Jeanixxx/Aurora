package com.aurora

import android.content.Context
import org.json.JSONObject
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/**
 * 0.30 (fase 3 del plan): el timbre de ntfy. Con la app ntfy instalada (distribuidor de UnifiedPush), Aurora le pide una
 * dirección y se la da al hub (POST /push). Cuando hay una orden que nadie recogió, el hub toca esa dirección; ntfy
 * despierta a Aurora ([TimbreService]) aunque Android la haya dormido, y Aurora pide la orden por el camino de siempre.
 * El aviso no trae nada de la orden. Sin ntfy todo sigue como antes (la espera abierta de [AuroraListener]).
 */
object Timbre {
    private const val PREFS = "timbre"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Elige distribuidor si hace falta (ntfy primero) y pide la dirección. Sin contraseña del hub no hace nada. */
    fun asegurar(ctx: Context) {
        HubClient.load(ctx)
        if (HubClient.token.isEmpty()) return
        runCatching {
            if (UnifiedPush.getAckDistributor(ctx) == null) {
                val elegido = TimbreElige.elegir(UnifiedPush.getDistributors(ctx), ctx.packageName) ?: return
                UnifiedPush.saveDistributor(ctx, elegido)
            }
            UnifiedPush.register(ctx)
        }
    }

    /** Cada minuto, desde la espera abierta: si el hub todavía no tiene la dirección, se la manda otra vez. */
    fun reintentar(ctx: Context) {
        val p = prefs(ctx)
        if (p.getString("direccion", "").orEmpty().isNotEmpty() && !p.getBoolean("enviada", false)) enviar(ctx)
    }

    fun nuevaDireccion(ctx: Context, url: String) {
        prefs(ctx).edit().putString("direccion", url).putBoolean("enviada", false).putString("fallo", "").apply()
        enviar(ctx)
    }

    fun quitada(ctx: Context) {
        prefs(ctx).edit().remove("direccion").putBoolean("enviada", false).apply()
        HubClient.load(ctx)
        if (HubClient.token.isNotEmpty()) HubClient.request("DELETE", "/push")
    }

    fun fallo(ctx: Context, motivo: String) {
        prefs(ctx).edit().putString("fallo", motivo).apply()
    }

    private fun enviar(ctx: Context) {
        val url = prefs(ctx).getString("direccion", "").orEmpty()
        if (url.isEmpty()) return
        HubClient.load(ctx)
        if (HubClient.token.isEmpty()) return
        // un hub anterior a 0.31 responde 404: queda como no enviada y se reintenta (no molesta, es una petición por minuto)
        HubClient.post("/push", JSONObject().put("endpoint", url).toString()) { r ->
            if (r.ok) prefs(ctx).edit().putBoolean("enviada", true).apply()
        }
    }

    /** Lo que dice el panel de conexiones. */
    fun estado(ctx: Context): Pair<TimbreElige.Tono, String> {
        val p = prefs(ctx)
        val distribuidor = runCatching { UnifiedPush.getAckDistributor(ctx) ?: UnifiedPush.getSavedDistributor(ctx) }.getOrNull()
            ?: runCatching { TimbreElige.elegir(UnifiedPush.getDistributors(ctx), ctx.packageName) }.getOrNull()
        return TimbreElige.estado(distribuidor, p.getString("direccion", "").orEmpty(), p.getBoolean("enviada", false),
            p.getString("fallo", "").orEmpty())
    }

    /** ¿Hay alguna app de UnifiedPush (ntfy u otra) en el teléfono? */
    fun hayDistribuidor(ctx: Context): Boolean =
        runCatching { TimbreElige.elegir(UnifiedPush.getDistributors(ctx), ctx.packageName) != null }.getOrDefault(false)
}

/** 0.30: lo que ntfy le entrega a Aurora. No se exporta: solo la librería de UnifiedPush le habla, desde la propia app. */
class TimbreService : PushService() {
    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) = Timbre.nuevaDireccion(applicationContext, endpoint.url)

    // el contenido no importa (es siempre el mismo aviso): solo dice «hay una orden», que se pide por GET /commands
    override fun onMessage(message: PushMessage, instance: String) = Ordenes.ahora(applicationContext)

    override fun onRegistrationFailed(reason: FailedReason, instance: String) = Timbre.fallo(applicationContext, reason.name)

    override fun onUnregistered(instance: String) = Timbre.quitada(applicationContext)
}
