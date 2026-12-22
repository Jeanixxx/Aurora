package capturas

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

/**
 * Un hub de mentira en 127.0.0.1 para las capturas: contesta lo mismo que el hub real (mismas rutas y forma de JSON) con
 * datos de muestra ([Muestra]). Así la app corre su código de siempre (HubClient, AgendaStore, TodayPage…) sin la PC.
 * Nada sale de la máquina que corre las pruebas. HTTP mínimo a mano (en las pruebas de Android no está el servidor del JDK).
 */
class HubFalso {
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val busy = AtomicInteger(0)
    /** Respuestas de /utterance según lo que se le dice (texto exacto). */
    val replies = HashMap<String, String>()
    /** Tiempo real que tarda en contestar /utterance (para ver «Pensando»). */
    @Volatile var thinkMs = 0L

    val base get() = "http://127.0.0.1:${server.localPort}"

    init {
        Thread {
            while (!server.isClosed) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                busy.incrementAndGet()
                Thread { try { serve(s) } finally { busy.decrementAndGet() } }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true; name = "hub-falso" }.start()
    }

    private fun line(input: InputStream): String {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) break
            if (c != '\r'.code) b.write(c)
        }
        return b.toString("UTF-8")
    }

    private fun serve(s: Socket) {
        s.use { sock ->
            try {
                val input = BufferedInputStream(sock.getInputStream())
                val first = line(input).split(" ")
                if (first.size < 2) return
                var length = 0
                while (true) {
                    val h = line(input)
                    if (h.isEmpty()) break
                    if (h.lowercase().startsWith("content-length:")) length = h.substringAfter(":").trim().toIntOrNull() ?: 0
                }
                val body = ByteArray(length)
                var read = 0
                while (read < length) { val n = input.read(body, read, length - read); if (n < 0) break; read += n }
                if (first[0] == "POST" && first[1].substringBefore("?") == "/utterance/stream") { stream(sock, String(body, Charsets.UTF_8)); return }
                val (code, out) = answer(first[0], first[1].substringBefore("?"), String(body, Charsets.UTF_8))
                val bytes = out.toByteArray(Charsets.UTF_8)
                val head = "HTTP/1.1 $code OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                sock.getOutputStream().apply { write(head.toByteArray(Charsets.US_ASCII)); write(bytes); flush() }
            } catch (e: Exception) {
                System.err.println("Hub falso: ${e.message}")
            }
        }
    }

    /**
     * 0.25: como el hub real, la respuesta en líneas JSON: una frase por línea mientras «se escribe» y al final el cierre
     * con todo lo de /utterance (show, ui, confirm…). Sin Content-Length: el cuerpo termina al cerrar la conexión.
     */
    private fun stream(sock: Socket, body: String) {
        val (_, whole) = answer("POST", "/utterance", body)
        val o = org.json.JSONObject(whole)
        val out = sock.getOutputStream()
        out.write("HTTP/1.1 200 OK\r\nContent-Type: application/x-ndjson; charset=utf-8\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
        out.flush()
        // las confirmaciones (sí/no) solo llegan en el cierre, igual que en el hub
        if (!o.optBoolean("confirm", false)) {
            com.aurora.LyricsText.lines(o.optString("reply")).forEach { s ->
                out.write((org.json.JSONObject().put("s", s).toString() + "\n").toByteArray(Charsets.UTF_8)); out.flush()
                Thread.sleep(250)
            }
        }
        out.write((o.put("done", true).toString() + "\n").toByteArray(Charsets.UTF_8)); out.flush()
    }

    val idle get() = busy.get() == 0

    private fun answer(method: String, path: String, body: String): Pair<Int, String> = when {
        method == "GET" && path == "/ping" -> 200 to """{"ok": true}"""
        method == "GET" && path == "/board" -> 200 to Muestra.board()
        method == "GET" && path == "/notes" -> 200 to Muestra.notes()
        method == "GET" && path == "/today" -> 200 to Muestra.today()
        method == "GET" && path == "/learned" -> 200 to Muestra.learned()
        method == "GET" && path == "/connectors" -> 200 to Muestra.connectors()
        method == "GET" && path == "/contacts/priority" -> 200 to Muestra.priority()
        method == "GET" && path == "/compras/sugerencias" -> 200 to Muestra.suggestions()
        method == "GET" && path == "/reminders/upcoming" -> 200 to """{"items": []}"""
        method == "GET" && path == "/commands" -> 200 to """{"items": []}"""
        method == "POST" && path == "/utterance" -> {
            if (thinkMs > 0) Thread.sleep(thinkMs)
            val text = Regex("\"text\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(body)?.groupValues?.get(1).orEmpty()
            200 to (replies[text] ?: """{"reply": "Listo, señor."}""")
        }
        method == "POST" && path == "/sync" -> 200 to """{"ok": true}"""
        else -> 200 to """{"ok": true}"""
    }

    fun stop() = runCatching { server.close() }
}
