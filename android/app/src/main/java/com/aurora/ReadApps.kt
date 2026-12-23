package com.aurora

import android.content.Context

/** Las apps que han mandado notificaciones y cuáles pidió la persona no leer. Se decide y se guarda en el teléfono. */
object ReadApps {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE)
    private fun set(ctx: Context, key: String) = prefs(ctx).getStringSet(key, null).orEmpty().toSet()

    fun muted(ctx: Context): Set<String> = set(ctx, "muted_apps")

    @Synchronized fun noticed(ctx: Context, pkg: String) {
        val seen = set(ctx, "seen_apps")
        if (pkg !in seen) prefs(ctx).edit().putStringSet("seen_apps", seen + pkg).apply()
    }

    private fun label(ctx: Context, pkg: String): String = runCatching {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg.substringAfterLast('.'))

    fun summary(ctx: Context): String = muted(ctx).size.let {
        if (it == 0) "Todas" else if (it == 1) "Todas menos una" else "Todas menos $it"
    }

    /** 0.32: (paquete, nombre, ¿se lee?) de las apps que han mandado algo, para la hoja «¿De qué apps leo?». */
    fun list(ctx: Context): List<Triple<String, String, Boolean>> {
        val off = muted(ctx)
        return AppFilter.sorted((set(ctx, "seen_apps") + off).map { it to label(ctx, it) }).map { Triple(it.first, it.second, it.first !in off) }
    }

    fun read(ctx: Context, pkg: String, on: Boolean) {
        prefs(ctx).edit().putStringSet("muted_apps", AppFilter.muted(muted(ctx), listOf(pkg), if (on) setOf(pkg) else emptySet())).apply()
    }
}
