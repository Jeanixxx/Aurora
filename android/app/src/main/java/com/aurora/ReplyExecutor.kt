package com.aurora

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
    private val byChat = mutableMapOf<String, StatusBarNotification>()

    private fun hasReply(sbn: StatusBarNotification) =
        sbn.notification.actions?.any { a -> a.remoteInputs?.isNotEmpty() == true } == true

    fun remember(sbn: StatusBarNotification) {
        val title = sbn.notification.extras.getCharSequence("android.title")?.toString() ?: return
        if (hasReply(sbn)) byChat[title] = sbn   // las notificaciones resumen no tienen "Responder": no las guardes
    }

    private fun find(chat: String): StatusBarNotification? {
        val q = chat.trim().lowercase()
        byChat[chat]?.let { return it }
        return byChat.entries.firstOrNull { (k, _) ->
            val t = k.lowercase(); t.contains(q) || q.contains(t)
        }?.value
    }

    fun reply(context: Context, chat: String, text: String): Pair<Boolean, String> {
        val sbn = find(chat)
            ?: return false to "no tengo una notificación reciente de \"$chat\" con botón de responder. Solo puedo responder a un mensaje que acaba de llegar"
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
