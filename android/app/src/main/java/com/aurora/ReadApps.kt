package com.aurora

import android.app.Activity
import android.app.AlertDialog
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
        if (it == 0) "Todas. Toca para elegir" else if (it == 1) "Todas menos una" else "Todas menos $it"
    }

    fun choose(act: Activity, done: () -> Unit) {
        val apps = AppFilter.sorted((set(act, "seen_apps") + muted(act)).map { it to label(act, it) })
        val dialog = AlertDialog.Builder(act).setTitle("¿De qué apps lee Aurora?")
        if (apps.isEmpty()) {
            dialog.setMessage("Aún no ha llegado ninguna notificación. Cuando lleguen, aquí podrás apagar las que no quieras.")
                .setPositiveButton("Entendido", null).show()
            return
        }
        val before = muted(act)
        val checked = BooleanArray(apps.size) { apps[it].first !in before }
        dialog.setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                val read = apps.filterIndexed { i, _ -> checked[i] }.mapTo(HashSet()) { it.first }
                prefs(act).edit().putStringSet("muted_apps", AppFilter.muted(before, apps.map { it.first }, read)).apply()
                done()
            }.show()
    }
}
