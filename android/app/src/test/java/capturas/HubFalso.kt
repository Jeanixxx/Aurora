package capturas

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Un hub de mentira en 127.0.0.1 para las capturas: contesta lo mismo que el hub real (mismas rutas y forma de JSON) con
 * datos de muestra ([Muestra]). Así la app corre su código de siempre (HubClient, AgendaStore, TodayPage…) sin la PC.
 * Nada sale de la máquina que corre las pruebas.
 */
class HubFalso {
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
    private val busy = AtomicInteger(0)
    @Volatile var lastDone = 0L
        private set
    /** Respuestas de /utterance según lo que se le dice (texto exacto). */
    val replies = HashMap<String, String>()
    /** Tiempo real que tarda en contestar /utterance (para ver «Pensando»). */
    @Volatile var thinkMs = 0L

    val base get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { ex ->
            busy.incrementAndGet()
            try {
                val path = ex.requestURI.path
                val method = ex.requestMethod
                val body = ex.requestBody.bufferedReader().readText()
                val (code, out) = answer(method, path, body)
                val bytes = out.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
                ex.sendResponseHeaders(code, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            } catch (e: Exception) {
                System.err.println("Hub falso: ${e.message}")
            } finally {
                lastDone = System.nanoTime()
                busy.decrementAndGet()
            }
        }
        server.start()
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

    fun stop() = server.stop(0)
}
