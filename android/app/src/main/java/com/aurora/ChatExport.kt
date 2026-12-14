package com.aurora

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Copia absolutamente todo el chat. Si es demasiado para el portapapeles, lo deja como archivo en Descargas. */
object ChatExport {
    private const val CLIPBOARD_LIMIT = 200_000   // más que esto el portapapeles de Android puede rechazarlo

    /** Devuelve lo que hay que decirle a la persona. */
    fun copyAll(ctx: Context): String {
        val all = ChatArchive.format(ChatArchive.entries())
        if (all.isEmpty()) return "Todavía no hay nada que copiar."
        val clip = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        if (all.length <= CLIPBOARD_LIMIT) {
            clip.setPrimaryClip(ClipData.newPlainText("Chat de Aurora", all))
            return "Copiado todo el chat."
        }
        val saved = if (Build.VERSION.SDK_INT >= 29) saveToDownloads(ctx, all) else null
        if (saved != null) return "Es muy largo para copiarlo: lo guardé en Descargas/Aurora/$saved."
        clip.setPrimaryClip(ClipData.newPlainText("Chat de Aurora", all.takeLast(CLIPBOARD_LIMIT)))
        return "Es muy largo: copié solo lo más reciente."
    }

    private fun saveToDownloads(ctx: Context, text: String): String? = runCatching {
        val name = "aurora-chat-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))}.txt"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Aurora")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: return@runCatching null
        name
    }.getOrNull()
}
