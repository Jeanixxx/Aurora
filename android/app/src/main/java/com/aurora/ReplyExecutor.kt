package com.aurora

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.StatusBarNotification

/**
 * Responde usando el botón "Responder" de una notificación reciente. Solo se llama con órdenes
 * confirmadas por el usuario. Siempre devuelve (éxito, detalle): el hub no debe afirmar un envío
 * que no ocurrió. 0.35: a qué chat va lo decide [Chats], con el nombre exacto y la app.
 */
object ReplyExecutor {
    private val chats = Chats<StatusBarNotification>()

    private fun accion(sbn: StatusBarNotification) = sbn.notification.actions?.firstOrNull { a -> a.remoteInputs?.isNotEmpty() == true }

    /** El nombre del chat tal como lo ve el hub: por ese mismo nombre llega después la orden de responder. */
    fun chatOf(extras: Bundle): String? =
        (extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: extras.getCharSequence(Notification.EXTRA_TITLE))?.toString()

    /** ¿Es un grupo? La app lo dice, o le puso título a la conversación (en un chat de dos no hace falta). */
    fun esGrupo(extras: Bundle): Boolean =
        extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) || !extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE).isNullOrBlank()

    fun remember(sbn: StatusBarNotification) {
        val title = chatOf(sbn.notification.extras) ?: return
        // las notificaciones resumen no tienen "Responder": no se guardan, y una que lo perdió se olvida
        if (accion(sbn) == null) chats.olvida(sbn.key)
        else chats.guarda(sbn.key, Chats.Chat(sbn.packageName, title, esGrupo(sbn.notification.extras), sbn.notification.shortcutId), sbn)
    }

    fun quita(clave: String) = chats.quita(clave)
    fun barra(claves: Set<String>) = chats.barra(claves)

    private fun nombre(ctx: Context): (String) -> String = { p ->
        runCatching { ctx.packageManager.run { getApplicationLabel(getApplicationInfo(p, 0)).toString() } }.getOrDefault(p)
    }

    /** La orden «chats»: lo que se puede contestar ahora. */
    fun chats(ctx: Context): String = Chats.json(chats.lista(), nombre(ctx))

    fun reply(context: Context, chat: String, text: String, app: String = ""): Pair<Boolean, String> {
        val e = chats.elige(chat, app)
        val uno = e as? Chats.Eleccion.Uno ?: return false to Chats.motivo(chat, e, nombre(context))
        val action = accion(uno.valor) ?: return false to "esa notificación ya no tiene botón de responder"
        return try {
            val input = action.remoteInputs.first()
            val intent = Intent()
            RemoteInput.addResultsToIntent(action.remoteInputs, intent, Bundle().apply { putCharSequence(input.resultKey, text) })
            action.actionIntent.send(context, 0, intent)
            true to "ok"
        } catch (e: PendingIntent.CanceledException) {
            chats.olvida(uno.clave)
            false to "la notificación de \"$chat\" ya expiró; pídele que te escriba otra vez"
        } catch (e: Exception) {
            false to "falló el envío: ${e.message}"
        }
    }
}
