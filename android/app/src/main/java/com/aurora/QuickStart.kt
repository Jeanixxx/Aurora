package com.aurora

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon

/**
 * 0.29: atajos al mantener presionado el ícono de Aurora: «Háblale» (abre escuchando), «Escríbele» (abre con el teclado)
 * y «Compras» (la lista). Se publican al abrir la app; no piden permisos. Cada uno también se puede arrastrar a la
 * pantalla de inicio como un ícono propio.
 */
object QuickStart {
    const val EXTRA_TYPE = "aurora_type"
    const val EXTRA_OPEN = "aurora_open"   // «compras»

    fun publish(ctx: Context) {
        val sm = ctx.getSystemService(ShortcutManager::class.java) ?: return
        fun intent() = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        fun shortcut(id: String, short: String, long: String, i: Intent) = ShortcutInfo.Builder(ctx, id)
            .setShortLabel(short).setLongLabel(long)
            .setIcon(Icon.createWithResource(ctx, R.drawable.ic_tile))
            .setIntent(i)
            .build()
        runCatching {
            sm.dynamicShortcuts = listOf(
                shortcut("hablar", "Háblale", "Hablar con Aurora", intent().putExtra(MainActivity.EXTRA_ASSIST, true)),
                shortcut("escribir", "Escríbele", "Escribirle a Aurora", intent().putExtra(EXTRA_TYPE, true)),
                shortcut("compras", "Compras", "Lista de compras", intent().putExtra(EXTRA_OPEN, "compras")),
            )
        }
    }
}
