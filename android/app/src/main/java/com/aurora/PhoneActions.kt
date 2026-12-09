package com.aurora

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.view.KeyEvent

/** Acciones que el hub pide al teléfono. Cada una devuelve (ok, detalle) para que Aurora solo diga lo que de verdad pasó. */
object PhoneActions {
    fun mediaKey(action: String): Int? = when (action) {
        "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
        "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
        "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
        "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        else -> null
    }

    fun media(ctx: Context, action: String): Pair<Boolean, String> {
        val code = mediaKey(action) ?: return false to "acción desconocida"
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return true to "ok"
    }

    /** Android solo deja abrir otra app desde el fondo si Aurora está a la vista; si no, deja un aviso que se toca. */
    fun navigate(ctx: Context, destination: String): Pair<Boolean, String> {
        val maps = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(destination)}"))
            .setPackage("com.google.android.apps.maps")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (maps.resolveActivity(ctx.packageManager) == null) return false to "no encontré Google Maps en el teléfono"
        if (CarActivity.visible || MainActivity.visible) {
            return runCatching { ctx.startActivity(maps); true to "ok" }.getOrElse { false to "Android no me dejó abrir Maps" }
        }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("nav", "Navegación", NotificationManager.IMPORTANCE_HIGH))
        nm.notify(
            destination.hashCode(),
            Notification.Builder(ctx, "nav")
                .setContentTitle("Aurora: ruta lista")
                .setContentText("Toca para navegar a $destination")
                .setSmallIcon(android.R.drawable.ic_dialog_map)
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(ctx, 2, maps, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .build(),
        )
        return false to "la pantalla no estaba a la vista; te dejé un aviso para tocar y navegar"
    }
}
