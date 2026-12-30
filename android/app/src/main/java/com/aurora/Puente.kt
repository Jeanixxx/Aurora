package com.aurora

import android.content.Intent
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * 0.32: el puente entre la interfaz (assets/interfaz, que dibuja un WebView) y el teléfono. La interfaz lo ve como window.Nativo
 * (puente.js). Aquí no hay pantallas ni reglas: lee la agenda, hace los cambios con [AgendaStore] y pasa lo demás a quien le toca
 * ([Charla], [Conexiones], [Hoy]).
 *
 * El WebView solo abre los archivos que vienen dentro de la app (MainActivity), así que nadie más llega a este puente. Los métodos con
 * @JavascriptInterface corren en un hilo aparte; todo lo que toca la agenda pasa por el hilo principal ([enPantalla]).
 */
class Puente(private val act: MainActivity) {
    companion object { const val ESPERA_MS = 5300L }   // lo que dura «Deshacer» (4.8 s) y un poco más

    private fun <T> enPantalla(f: () -> T): T { val t = FutureTask(f); act.runOnUiThread(t); return t.get(8, TimeUnit.SECONDS) }
    private fun ui(f: () -> Unit) = act.runOnUiThread(f)

    // ---------------------------------------------------------------- la agenda

    /** Lo último que la interfaz ya sabe de la agenda: no se le repite lo mismo. */
    private var sabe = ""
    private var cambiando = false
    /** Cada cambio que se puede deshacer lleva una ficha. */
    private val fichas = LinkedHashMap<Int, List<AgendaStore.Pending>>()
    private var ficha = 0

    private fun agenda(): JSONObject = Interfaz.agenda(AgendaStore.state, AgendaStore.pairs, AgendaStore.suggestions, AgendaStore.online, AgendaStore.queued, AgendaStore.today())
        .also { sabe = it.toString() }

    /** La agenda cambió por otro lado (el hub contestó, llegó algo de la PC): se le cuenta a la interfaz. */
    fun agendaCambio() {
        if (cambiando) return
        val antes = sabe
        val a = agenda()
        if (sabe != antes) act.decir("agenda", a)
    }

    /** La interfaz ya cargó y puso la esfera donde está el ícono. */
    @JavascriptInterface fun listo() { act.runOnUiThread { act.destapa() } }

    @JavascriptInterface fun estado(): String = enPantalla {
        JSONObject().put("agenda", agenda()).put("hoy", act.hoy.estado()).put("sabe", act.hoy.sabido()).put("conex", act.conexiones.json()).put("coche", act.estadoCoche())
            .put("bordes", act.margenes).put("version", BuildConfig.VERSION_NAME).put("vib", Haptics.enabled).put("letra", TextScale.level(act))
            .put("tema", Look.name(act)).put("oscuro", Look.dark(act)).put("ir", act.ir.also { act.ir = "" }).toString()
    }

    /**
     * Hace uno o varios cambios, todos o ninguno. [tarde]: lo que borra sale del teléfono hasta que pasa «Deshacer».
     * Devuelve { n: fichas, ids: lo creado, agenda } o { no: por qué no, agenda }.
     */
    @JavascriptInterface fun cambiar(texto: String, tarde: Boolean): String = enPantalla {
        val r = JSONObject()
        try {
            cambiando = true
            val l = Interfaz.cambios(texto) { AgendaStore.newTmpId() }
            val no = Interfaz.problema(AgendaStore.state, l, AgendaStore.today(), AgendaStore.nowIso())
            if (no != null) r.put("no", no) else {
                fichas[++ficha] = l.map { AgendaStore.act(it, if (tarde && it.op == "delete") ESPERA_MS else 0) }
                while (fichas.size > 60) fichas.remove(fichas.keys.first())
                r.put("n", JSONArray().put(ficha))
                    .put("ids", JSONArray().also { a -> l.filter { it.op == "add" }.forEach { a.put((when (it.kind) { Change.NOTE -> "n"; Change.REMINDER -> "r"; else -> "t" }) + it.id) } })
            }
        } catch (e: Exception) { r.put("no", "No pude guardarlo: ${e.message}") } finally { cambiando = false }
        r.put("agenda", agenda()).toString()
    }

    @JavascriptInterface fun deshacer(cuales: String): String = enPantalla {
        try {
            cambiando = true
            val a = JSONArray(cuales)
            (0 until a.length()).map { a.getInt(it) }.sortedDescending().forEach { n -> fichas.remove(n)?.asReversed()?.forEach { AgendaStore.undo(it) } }
        } finally { cambiando = false }
        agenda().toString()
    }

    /** Algo abierto que parece lo mismo que lo que se va a crear, o "". */
    @JavascriptInterface fun gemelo(texto: String): String = enPantalla { Interfaz.gemelo(AgendaStore.state, texto)?.let { Interfaz.item(it).toString() } ?: "" }

    /** Las citas del calendario del teléfono de un mes («2026-12»). */
    @JavascriptInterface fun citas(mes: String): String {
        val d = LocalDate.parse("$mes-01")
        CalendarReader.forget()   // 0.35: la pantalla guarda el mes y solo pregunta cuando pudo cambiar: nada de copias de hace 30 s
        return Interfaz.citas(mes, CalendarReader.between(act, d, d.lengthOfMonth()).orEmpty()).toString()
    }

    @JavascriptInterface fun historial(kind: String, id: Int) = ui {
        AgendaStore.history(kind, id) { l, e -> act.decir("historial", JSONObject().put("l", JSONArray(l.orEmpty())).apply { if (e != null) put("e", e) }) }
    }

    /** Dos cosas repetidas: [cual] es «a» o «b» (con cuál quedarse) o vacío (son distintas). */
    @JavascriptInterface fun par(key: String, cual: String) = ui {
        val p = AgendaStore.pairs.firstOrNull { it.key == key } ?: return@ui
        AgendaStore.resolve(p, when (cual) { "a" -> p.a; "b" -> p.b; else -> null }) { e -> act.decir("aviso", e ?: if (cual.isEmpty()) "Se quedan las dos" else "Quedó una") }
    }

    @JavascriptInterface fun terminarCompra() = ui { AgendaStore.clearBought { e -> act.decir("aviso", e ?: "Compra terminada") } }

    @JavascriptInterface fun compartir(tienda: String) = ui {
        val t = Shopping.share(AgendaStore.state.items, tienda.ifEmpty { null })
        if (t.isEmpty()) act.decir("aviso", "La lista está vacía")
        else runCatching { act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), null)) }
    }

    @JavascriptInterface fun actualizar() = ui { act.alDia() }

    /**
     * 0.35: el botón listo de un pendiente: {kind, who, text}. Lo tocó la persona viendo a quién y qué dice: esa es su aprobación.
     * Devuelve "" si se hizo, o por qué no.
     */
    @JavascriptInterface fun paso(texto: String): String = runCatching { PasoTelefono.haz(act, texto) }.getOrElse { "No pude hacerlo (${it.javaClass.simpleName})." }

    // ---------------------------------------------------------------- hablar con Aurora

    @JavascriptInterface fun escucha(): String = enPantalla { act.charla.escucha() }
    @JavascriptInterface fun paraOido() = ui { act.charla.termina() }
    @JavascriptInterface fun calla() = ui { act.charla.calla() }
    @JavascriptInterface fun decir(n: Int, texto: String, voz: Boolean) = ui { act.charla.manda(n, texto, voz) }
    @JavascriptInterface fun otra(n: Int) = ui { act.charla.otraVez(n) }

    /** Lo último que hablaron, del archivo del teléfono (puede pesar 20 MB: se lee aparte). */
    @JavascriptInterface fun conversacion() {
        Thread {
            val l = ChatArchive.entries().orEmpty().takeLast(80)
            act.decir("conversacion", JSONArray().also { a -> l.forEach { a.put(JSONObject().put("m", it.mine).put("x", it.text)) } })
        }.start()
    }
    @JavascriptInterface fun copiarChat() { Thread { act.decir("aviso", ChatExport.copyAll(act.applicationContext)) }.start() }
    @JavascriptInterface fun borrarChat() = ChatArchive.clear()

    // ---------------------------------------------------------------- tú y Aurora

    @JavascriptInterface fun sabe() = ui { act.hoy.pideSabido() }
    @JavascriptInterface fun olvida(id: String) = ui { act.hoy.olvida(id) }
    @JavascriptInterface fun recuerda(id: String) = ui { act.hoy.recuerda(id) }
    @JavascriptInterface fun vips(nombre: String, agregar: Boolean) = ui { act.hoy.prioritarios(nombre, agregar) }
    @JavascriptInterface fun revisar() = ui { act.conexiones.revisa() }
    @JavascriptInterface fun conexion(id: String, que: String, campos: String) = ui { act.conexiones.toca(id, que, JSONObject(campos)) }
    @JavascriptInterface fun leerApp(paquete: String, si: Boolean) = ui { ReadApps.read(act, paquete, si); act.conexiones.revisa() }

    /** «on», «off», «descarga», «resumen» o «callado». */
    @JavascriptInterface fun coche(que: String) = ui {
        when (que) {
            "on" -> act.enciendeCoche()
            "off" -> CarVoiceService.stop(act)
            "descarga" -> act.conexiones.bajaPalabra()
            "resumen", "callado" -> CarPrefs.setBriefing(act, que == "resumen")
        }
    }

    @JavascriptInterface fun abaco(): Boolean {
        val i = act.packageManager.getLaunchIntentForPackage("mx.abaco.app") ?: return false
        ui { runCatching { act.startActivity(i) } }
        return true
    }

    // ---------------------------------------------------------------- el teléfono

    @JavascriptInterface fun vibra(gesto: String) = ui { Vibra.tocar(act.web, gesto) }
    @JavascriptInterface fun vibrar(si: Boolean) = Haptics.set(act, si)
    @JavascriptInterface fun letra(nivel: Int) = ui { TextScale.set(act, nivel); act.letra() }
    /** Con las compras a la vista la pantalla no se apaga (0.27). */
    @JavascriptInterface fun despierta(si: Boolean) = ui { act.despierta(si) }

    /** Guarda la apariencia (noche, dia o auto) y dice cuál toca ahora: noche o dia. */
    @JavascriptInterface fun tema(nombre: String): String {
        Look.set(act, nombre)
        ui { act.barras() }
        return if (Look.dark(act)) "noche" else "dia"
    }
}
