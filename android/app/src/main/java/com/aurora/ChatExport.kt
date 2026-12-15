package com.aurora

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.provider.MediaStore
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Copia absolutamente todo el chat. Si es demasiado para el portapapeles, lo deja como archivo en Descargas.
 *  Lee un archivo grande: llámala fuera del hilo de la pantalla. */
object ChatExport {
    private const val CLIPBOARD_LIMIT = 200_000   // más que esto el portapapeles de Android puede rechazarlo

    /** Devuelve lo que hay que decirle a la persona. */
    fun copyAll(ctx: Context): String = try {
        val entries = ChatArchive.entries()
        val all = entries?.let { ChatArchive.format(it) }
        when {
            entries == null || all == null -> "No pude leer el chat guardado. Intenta de nuevo."
            all.isEmpty() -> "Todavía no hay nada que copiar."
            all.length <= CLIPBOARD_LIMIT -> { clip(ctx, all); "Copiado todo el chat." }
            else -> (if (Build.VERSION.SDK_INT >= 29) saveToDownloads(ctx, all) else null)
                ?.let { "Es muy largo para copiarlo: lo guardé en Descargas/Aurora/$it." }
                ?: run { clip(ctx, all.takeLast(CLIPBOARD_LIMIT)); "Es muy largo para este teléfono: copié solo lo más reciente." }
        }
    } catch (e: Throwable) {
        android.util.Log.w("Aurora", "No pude copiar el chat", e)
        "No pude copiar el chat: es demasiado grande para este teléfono."
    }

    /** Marcado como sensible: el teclado y la vista previa del sistema no lo muestran. */
    private fun clip(ctx: Context, text: String) {
        val data = ClipData.newPlainText("Chat de Aurora", text)
        if (Build.VERSION.SDK_INT >= 24) data.description.extras = PersistableBundle().apply {
            putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
        }
        val manager = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        android.os.Handler(android.os.Looper.getMainLooper()).post { manager.setPrimaryClip(data) }
    }

    private fun saveToDownloads(ctx: Context, text: String): String? = runCatching {
        val name = "aurora-chat-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))}.txt"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Aurora")
            put(MediaStore.Downloads.IS_PENDING, 1)   // otras apps no lo ven a medias
        }
        val resolver = ctx.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
        val ok = resolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)); true } ?: false
        if (!ok) { resolver.delete(uri, null, null); return@runCatching null }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        name
    }.getOrNull()
}
