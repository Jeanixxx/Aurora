package com.aurora

import android.content.Context
import android.os.Bundle
import org.json.JSONObject

/**
 * 0.26: las apps propias de Jean como herramientas de Aurora (contrato en docs/apps-conectadas.md). El hub manda
 * «app_tools» (qué ofrece la app) o «app_run» (usar una herramienta, ya confirmada si cambia algo); aquí se le pasa a la
 * app por su ContentProvider «<paquete>.aurora» y lo que responde vuelve al hub como acuse.
 * Antes de hablarle se comprueba que ese proveedor sea de verdad del paquete esperado: otra app no puede hacerse pasar
 * por ella. La app, por su lado, comprueba que quien llama es Aurora con su firma.
 */
object AppLinks {
    class Link(val pkg: String, val name: String) { val authority get() = "$pkg.aurora" }

    /** Las que Aurora sabe buscar; la clave es la misma que usa el hub (aurora/app_links.py). */
    val KNOWN = mapOf("filament" to Link("mx.taller.app", "Filament Studio"))

    fun tools(ctx: Context, app: String): Pair<Boolean, String> = call(ctx, app, "tools", "", JSONObject())

    /** [requestId] = id de la orden del hub: si llega dos veces, la app no lo hace dos veces. */
    fun run(ctx: Context, app: String, requestId: String, tool: String, args: JSONObject): Pair<Boolean, String> =
        call(ctx, app, "run", requestId, JSONObject().put("tool", tool).put("args", args))

    private fun call(ctx: Context, app: String, method: String, requestId: String, request: JSONObject): Pair<Boolean, String> {
        val link = KNOWN[app] ?: return false to "Aurora no conoce la app «$app»."
        val owner = ctx.packageManager.resolveContentProvider(link.authority, 0)?.packageName
        if (owner == null) return false to "${link.name} no está instalada o aún no se conecta con Aurora."
        if (owner != link.pkg) return false to "Otra app ($owner) dice ser ${link.name}; no le hablo."
        val out = try {
            ctx.contentResolver.call(link.authority, method, requestId, Bundle().apply { putString("json", request.toString()) })
        } catch (e: Exception) {
            return false to "${link.name} no respondió (${e.javaClass.simpleName})."
        }
        return AppLinkReply.interpret(link.name, method, out?.getString("result"))
    }
}
