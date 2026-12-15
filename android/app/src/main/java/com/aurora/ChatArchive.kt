package com.aurora

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/** Todo el chat, guardado solo en este teléfono, para poder copiarlo completo aunque la pantalla ya no lo tenga. */
object ChatArchive {
    data class Entry(val at: Long, val mine: Boolean, val text: String)

    private const val MAX_BYTES = 20L * 1024 * 1024   // al pasarse se descarta lo más viejo
    private val writer = Executors.newSingleThreadExecutor()
    private var file: File? = null

    fun init(ctx: Context) { if (file == null) file = File(ctx.applicationContext.filesDir, "chat-archive.jsonl") }

    fun append(m: Conversation.Msg, at: Long = System.currentTimeMillis()) {
        val f = file ?: return
        val line = encode(Entry(at, m.mine, m.text)) + "\n"
        writer.execute {
            runCatching { trim(f) }.onFailure { android.util.Log.w("Aurora", "No pude recortar el chat guardado", it) }
            runCatching { f.appendText(line) }.onFailure { android.util.Log.w("Aurora", "No pude guardar un mensaje del chat", it) }
        }
    }

    /** Lo que se escribió hasta ahora (espera a que termine de guardarse lo pendiente), o null si no se pudo leer.
     *  Lee un archivo de hasta 20 MB: nunca desde el hilo de la pantalla. */
    fun entries(): List<Entry>? {
        val f = file ?: return emptyList()
        return try {
            writer.submit<List<Entry>> { if (f.exists()) f.readLines().mapNotNull(::decode) else emptyList() }.get()
        } catch (e: Throwable) {   // incluye quedarse sin memoria: se dice, no se finge que está vacío
            android.util.Log.w("Aurora", "No pude leer el chat guardado", e)
            null
        }
    }

    fun clear() { file?.let { f -> writer.execute { runCatching { f.delete() } } } }

    private fun trim(f: File) {
        if (!f.exists() || f.length() < MAX_BYTES) return
        val lines = f.readLines()
        // primero el archivo nuevo completo, luego el cambio: si el teléfono se apaga a la mitad no se pierde todo
        AtomicWrite.file(f) { out -> out.bufferedWriter().apply { lines.drop(lines.size / 4).forEach { write(it); write("\n") }; flush() } }
    }

    fun encode(e: Entry): String = JSONObject().put("t", e.at).put("m", e.mine).put("x", e.text).toString()

    fun decode(line: String): Entry? = runCatching {
        JSONObject(line).let { Entry(it.getLong("t"), it.getBoolean("m"), it.getString("x")) }
    }.getOrNull()

    /** El chat como texto: «[14/12/2026 09:41] Tú: …». */
    fun format(entries: List<Entry>, zone: ZoneId = ZoneId.systemDefault()): String {
        val stamp = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
        return entries.joinToString("\n\n") { "[${Instant.ofEpochMilli(it.at).atZone(zone).format(stamp)}] ${if (it.mine) "Tú" else "Aurora"}: ${it.text}" }
    }
}
