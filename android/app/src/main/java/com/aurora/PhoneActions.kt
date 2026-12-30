package com.aurora

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.MediaStore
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
        if (action == "pause" && !am.isMusicActive) return true to "ok, no había nada sonando"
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
        if (canLaunch(ctx)) {
            return runCatching { ctx.startActivity(maps); true to "ok" }.getOrElse { false to "Android no me dejó abrir Maps" }
        }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled())   // el aviso se perdería en silencio
            return false to "la pantalla no estaba a la vista y las notificaciones de Aurora están apagadas; abre Aurora y vuelve a pedirlo"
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

    /**
     * Android solo deja abrir otra app (Maps, Spotify, el marcador) desde el fondo si Aurora está a la vista
     * o si la persona dio el permiso «Mostrar sobre otras apps», que existe justo para esto.
     */
    private fun canLaunch(ctx: Context) = CarActivity.visible || MainActivity.visible || android.provider.Settings.canDrawOverlays(ctx)

    private fun granted(ctx: Context, perm: String) = ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    /** Nombres de tus contactos, para que el dictado los reconozca; vacío sin permiso. */
    fun contacts(ctx: Context): List<String> =
        if (granted(ctx, Manifest.permission.READ_CONTACTS)) runCatching { contactNames(ctx).keys.toList() }.getOrDefault(emptyList()) else emptyList()

    /** Apps que se pueden abrir: nombre visible → paquete. */
    fun apps(ctx: Context): Map<String, String> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return ctx.packageManager.queryIntentActivities(launcher, 0)
            .associate { it.loadLabel(ctx.packageManager).toString() to it.activityInfo.packageName }
    }

    private fun contactNames(ctx: Context): Map<String, String> {
        val out = linkedMapOf<String, String>()
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null,
            // con varios números gana el que la persona marcó como predeterminado, luego el principal, luego el celular
            "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC, ${ContactsContract.CommonDataKinds.Phone.IS_PRIMARY} DESC, " +
                "CASE WHEN ${ContactsContract.CommonDataKinds.Phone.TYPE} = ${ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE} THEN 0 ELSE 1 END",
        )?.use { c -> while (c.moveToNext()) out.putIfAbsent(c.getString(0) ?: continue, c.getString(1) ?: continue) }
        return out
    }

    /** Llama a un contacto o número. Ante varios contactos parecidos no adivina: los dice para que el usuario elija. */
    fun call(ctx: Context, who: String): Pair<Boolean, String> {
        val number: String
        var matched: String? = null   // el nombre real del contacto: el hub aprende de ahí cómo le dices («amorcito» = Rosa)
        if (ContactMatch.isNumber(who)) number = who.filter { it.isDigit() || it == '+' } else {
            if (!granted(ctx, Manifest.permission.READ_CONTACTS)) return false to "falta el permiso de contactos (actívalo en el panel de la app)"
            val all = contactNames(ctx)
            when (val r = ContactMatch.pick(who, all.keys.toList())) {
                is ContactMatch.Result.None -> return false to "no encontré a «$who» en tus contactos"
                is ContactMatch.Result.Many -> return false to "hay varios: ${r.names.joinToString(", ")}"
                is ContactMatch.Result.One -> { number = all.getValue(r.name); matched = r.name }
            }
        }
        val direct = granted(ctx, Manifest.permission.CALL_PHONE)
        val intent = Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!canLaunch(ctx)) return false to "Android no deja llamar con la pantalla apagada. Activa «Abrir apps con la pantalla apagada» en el panel de Aurora, o abre Aurora y vuelve a pedirlo"
        // el nombre va al final y completo; «parcial» avisa que no era exactamente lo que se dijo, para que Aurora aclare a quién llama
        val who2 = matched?.let { (if (ContactMatch.exact(who, it)) "" else "|parcial=1") + "|nombre=$it" }.orEmpty()
        return runCatching { ctx.startActivity(intent); true to ((if (direct) "ok" else "ok, abrí el marcador: toca llamar") + who2) }
            .getOrElse { false to "Android no me dejó iniciar la llamada" }
    }

    /** Pide la búsqueda a UNA app concreta (nunca un selector). Si no está instalada, lo dice en vez de usar otra. */
    fun music(ctx: Context, query: String, appId: String): Pair<Boolean, String> {
        val app = MusicApps.byId(appId) ?: return false to "app de música desconocida: $appId"
        if (ctx.packageManager.getLaunchIntentForPackage(app.pkg) == null) return false to "no_instalada"
        val intent = when (app.kind) {
            // YouTube normal no reproduce por búsqueda de medios: se abre su búsqueda de resultados
            MusicApps.Kind.YOUTUBE -> Intent(Intent.ACTION_SEARCH).putExtra("query", query)
            else -> Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                .putExtra(android.app.SearchManager.QUERY, query)
        }.setPackage(app.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!canLaunch(ctx)) return false to "Android no deja abrir la música con la pantalla apagada. Activa «Abrir apps con la pantalla apagada» en el panel de Aurora, o abre Aurora y vuelve a pedirlo"
        return runCatching { ctx.startActivity(intent); true to "ok" }
            .recoverCatching {   // respaldo: abrir la misma app aunque no acepte la búsqueda directa
                ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(app.pkg)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true to "ok, abrí ${app.label} pero no aceptó la búsqueda; busca «$query» ahí"
            }
            .getOrElse { false to "${app.label} no respondió" }
    }

    /** Abre una app instalada por su nombre. Ante varias parecidas no adivina: las dice para que el usuario elija. */
    fun openApp(ctx: Context, name: String): Pair<Boolean, String> {
        val pm = ctx.packageManager
        val apps = apps(ctx)
        return when (val r = ContactMatch.pick(name, apps.keys.toList())) {
            is ContactMatch.Result.None -> false to "no encontré una app llamada «$name»"
            is ContactMatch.Result.Many -> false to "varias: ${r.names.joinToString(", ")}"
            is ContactMatch.Result.One -> {
                if (!canLaunch(ctx)) false to "Android no deja abrir apps con la pantalla apagada. Activa «Abrir apps con la pantalla apagada» en el panel de Aurora"
                else runCatching {
                    ctx.startActivity(pm.getLaunchIntentForPackage(apps.getValue(r.name))!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true to "ok"
                }.getOrElse { false to "Android no me dejó abrir ${r.name}" }
            }
        }
    }
}
