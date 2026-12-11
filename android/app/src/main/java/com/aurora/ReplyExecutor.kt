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
 * que no ocurrió.
 */
object ReplyExecutor {
    // se escribe desde el hilo del lector de notificaciones y se lee desde el de órdenes
    private val byChat = java.util.concurrent.ConcurrentHashMap<String, StatusBarNotification>()

    private fun hasReply(sbn: StatusBarNotification) =
        sbn.notification.actions?.any { a -> a.remoteInputs?.isNotEmpty() == true } == true

    /** El nombre del chat tal como lo ve el hub: por ese mismo nombre llega después la orden de responder. */
    fun chatOf(extras: Bundle): String? =
        (extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: extras.getCharSequence(Notification.EXTRA_TITLE))?.toString()

    fun remember(sbn: StatusBarNotification) {
        val title = chatOf(sbn.notification.extras) ?: return
        if (hasReply(sbn)) byChat[title] = sbn   // las notificaciones resumen no tienen "Responder": no las guardes
    }

    fun reply(context: Context, chat: String, text: String): Pair<Boolean, String> {
        // un mensaje confirmado nunca va a «el primero que se parezca»: un solo chat claro, o no se envía
        val sbn = when (val r = ContactMatch.pick(chat, byChat.keys.toList())) {
            is ContactMatch.Result.One -> byChat[r.name]
            is ContactMatch.Result.Many -> return false to "hay varios chats que encajan con \"$chat\" (${r.names.joinToString(", ")}); no envié nada para no equivocarme"
            ContactMatch.Result.None -> null
        } ?: return false to "no tengo una notificación reciente de \"$chat\" con botón de responder. Solo puedo responder a un mensaje que acaba de llegar"
        val action = sbn.notification.actions?.firstOrNull { a -> a.remoteInputs?.isNotEmpty() == true }
            ?: return false to "esa notificación ya no tiene botón de responder"
        return try {
            val input = action.remoteInputs.first()
            val intent = Intent()
            RemoteInput.addResultsToIntent(action.remoteInputs, intent, Bundle().apply { putCharSequence(input.resultKey, text) })
            action.actionIntent.send(context, 0, intent)
            true to "ok"
        } catch (e: PendingIntent.CanceledException) {
            false to "la notificación de \"$chat\" ya expiró; pídele que te escriba otra vez"
        } catch (e: Exception) {
            false to "falló el envío: ${e.message}"
        }
    }
}
