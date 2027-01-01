package com.aurora

import android.content.Context
import android.os.Bundle
import org.json.JSONObject

/**
 * 0.26: las apps propias de Jean como herramientas de Aurora (contrato en docs/apps-conectadas.md). El hub manda
 * «app_tools» (qué ofrece la app) o «app_run» (usar una herramienta, ya confirmada si cambia algo); aquí se le pasa a la
 * app por su ContentProvider «<paquete>.aurora» y lo que responde vuelve al hub como acuse.
 * Antes de hablarle se comprueba que ese proveedor sea de verdad del paquete esperado: otra app no puede hacerse pasar
 * por ella. 0.28: además debe estar firmada con el certificado de sus APK publicadas ([Link.sha256]); la app, por su
 * lado, comprueba que quien llama es Aurora con su firma.
 */
object AppLinks {
    /** [sha256]: huella del certificado con que se publican las APK de la app (dato público del certificado). */
    class Link(val pkg: String, val name: String, val sha256: String) { val authority get() = "$pkg.aurora" }

    /** Las que Aurora sabe buscar; la clave es la misma que usa el hub (aurora/app_links.py). */
    val KNOWN = mapOf(
        // Filament Studio: releases de Jeanixxx/Filament-Studio, llave keystore/taller.jks de ese repo.
        "filament" to Link("mx.taller.app", "Filament Studio", "7AE31F9235ECBBE3DE479F29EE0EA166AD48F3C21E3802D114D541842C704BC5"),
        // 0.33.1: JeanLauncher, la pantalla de inicio: releases de Jeanixxx/JeanLauncher.
        "inicio" to Link("io.github.jeanixxx.jeanlauncher", "JeanLauncher", "DD019E576906D6C2ECC54B49A5B3AFA4B940521F7AA16996723DB855DCF28029"),
        // 0.34: Eureka, los mapas de ideas: releases de Jeanixxx/Eureka. Es el mismo certificado que «eurekaPublicada» en build.gradle.kts.
        "eureka" to Link("mx.eureka.app", "Eureka", "66436E11B838832DB0EA65F418A113CDAD5875F0B04DC95659FFA6E5955777D3"),
        // 0.35: Ábaco, sus finanzas: release «ultima» de Jeanixxx/-baco-app. La huella salió del bloque de firma v2 de ese APK y es la
        // misma del certificado de app/abaco-fija.jks, la llave fija de su repo.
        "abaco" to Link("mx.abaco.app", "Ábaco", "62B847A74E04108A99C0C4099F8242FC10EEA7B379C92ECDF4A45438941D7C5D"),
    )

    fun tools(ctx: Context, app: String): Pair<Boolean, String> = call(ctx, app, "tools", "", JSONObject())

    /** [requestId] = id de la orden del hub: si llega dos veces, la app no lo hace dos veces. */
    fun run(ctx: Context, app: String, requestId: String, tool: String, args: JSONObject): Pair<Boolean, String> =
        call(ctx, app, "run", requestId, JSONObject().put("tool", tool).put("args", args))

    /** Por qué no hablarle a la app que dice ser [link], o null si es ella. */
    fun desconfia(ctx: Context, link: Link): String? {
        val owner = ctx.packageManager.resolveContentProvider(link.authority, 0)?.packageName
        val huellas = if (owner == link.pkg) Firmas.huellas(ctx, owner) else emptyList()
        return AppLinkReply.distrust(link.name, link.pkg, link.sha256, owner, huellas)
    }

    private fun call(ctx: Context, app: String, method: String, requestId: String, request: JSONObject): Pair<Boolean, String> {
        val link = KNOWN[app] ?: return false to "Aurora no conoce la app «$app»."
        desconfia(ctx, link)?.let { return false to it }
        fun pide() = ctx.contentResolver.call(link.authority, method, requestId, Bundle().apply { putString("json", request.toString()) })
        val out = try {
            // 0.35: Android puede tener la app dormida y contestar vacío la primera vez. Se repite con el mismo id: si sí lo hizo, no lo hace dos veces
            pide() ?: run { Thread.sleep(2_500); pide() }
        } catch (e: Exception) {
            return false to AppLinkReply.sinRespuesta(link.name, method, e)
        }
        return AppLinkReply.interpret(link.name, method, out?.getString("result"))
    }
}
