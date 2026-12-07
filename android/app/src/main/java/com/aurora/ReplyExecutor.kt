package com.aurora

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.StatusBarNotification

/** Responde usando la acción "Responder" de la notificación. Solo se llama con órdenes confirmadas del hub. */
object ReplyExecutor {
    private val byChat = mutableMapOf<String, StatusBarNotification>()

    fun remember(sbn: StatusBarNotification) {
        sbn.notification.extras.getCharSequence("android.title")?.toString()?.let { byChat[it] = sbn }
    }

    fun reply(context: Context, chat: String, text: String): Boolean {
        val sbn = byChat[chat] ?: return false
        val action = sbn.notification.actions?.firstOrNull { a -> a.remoteInputs?.isNotEmpty() == true } ?: return false
        val input = action.remoteInputs.first()
        val bundle = Bundle().apply { putCharSequence(input.resultKey, text) }
        val intent = Intent()
        RemoteInput.addResultsToIntent(action.remoteInputs, intent, bundle)
        action.actionIntent.send(context, 0, intent)
        return true
    }
}
