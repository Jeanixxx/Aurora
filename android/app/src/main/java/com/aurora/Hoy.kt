package com.aurora

import android.content.Context
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject

/**
 * 0.32: lo que la interfaz enseña y no es la agenda: mensajes sin leer (hub), dinero (la copia de Ábaco), lo que Aurora sabe de ti y los
 * contactos prioritarios. Cada cosa se pide aparte y se cuenta a la interfaz cuando llega.
 */
class Hoy(private val act: MainActivity) {
    private var mensajes = JSONObject().put("n", 0).put("l", JSONArray())
    private var dinero: JSONObject? = null
    private val guardado get() = act.getSharedPreferences("aurora", Context.MODE_PRIVATE)
    private var sabe: List<PageItem> = emptyList()
    private val olvidos = LinkedHashMap<String, Runnable>()

    fun estado(): JSONObject = JSONObject().put("msg", mensajes).put("money", dinero ?: JSONObject.NULL)
        .put("gasto", Gasto.deHoy(guardado.getString("gasto", null), AgendaStore.today()) ?: JSONObject.NULL)   // sin conexión se ve el último, si es de hoy
    fun sabido(): JSONArray = JSONArray().also { a -> sabe.forEach { a.put(JSONObject().put("id", it.key).put("t", it.text)) } }

    fun pide() {
        Gasto.alCambiar = { pideGasto() }
        pideGasto()
        Thread {
            val (ok, copia) = AbacoReader.read(act)
            val m = if (ok) TodayCards.moneyTile(copia) else null
            act.runOnUiThread { dinero = m?.let { JSONObject().put("v", Interfaz.dinero(it.first)).put("d", it.second) }; act.decir("hoy", estado()) }
        }.start()
        if (HubClient.token.isNotEmpty()) HubClient.get("/today") { r ->
            val o = (if (r.ok) runCatching { JSONObject(r.body) }.getOrNull() else null) ?: return@get
            act.runOnUiThread {
                mensajes = JSONObject().put("n", o.optInt("unread_count")).put("l", o.optJSONArray("unread") ?: JSONArray())
                act.decir("hoy", estado())
            }
        }
    }

    /**
     * 0.35: cuánto se puede gastar hoy. Va en su propio hilo porque puede tardar medio minuto: para contestar, el hub le pide a este mismo
     * teléfono la copia de Ábaco. Un hub viejo contesta 404 y no se enseña nada.
     */
    private fun pideGasto() {
        if (HubClient.token.isEmpty() || !Gasto.turno.toca(SystemClock.elapsedRealtime(), AgendaStore.today())) return
        Thread {
            val r = try { HubClient.call("GET", "/finanzas", readTimeout = 40_000) } catch (e: Exception) { Resp(false, "", 0) }
            Gasto.turno.llego(SystemClock.elapsedRealtime(), r.ok || r.code == 404)
            if (r.ok) Gasto.lee(r.body, AgendaStore.today())?.let { g ->
                guardado.edit().putString("gasto", g.toString()).apply()
                act.decir("gasto", g)
            }
            if (Gasto.alCambiar != null) act.runOnUiThread { if (Gasto.turno.pendiente) pideGasto() }   // se anotó algo mientras tanto
        }.start()
    }

    // ---------------------------------------------------------------- lo que sé de ti

    fun pideSabido() {
        if (HubClient.token.isEmpty()) return
        HubClient.get("/learned") { r ->
            if (r.ok) act.runOnUiThread { sabe = PageData.learned(r.body).filter { it.key !in olvidos }; act.decir("sabe", sabido()) }
        }
    }

    /** Olvidar espera lo que dura «Deshacer» y luego se le pide al hub. «todo»: al momento (ya se confirmó). */
    fun olvida(id: String) {
        if (id == "todo") { sabe = emptyList(); borra("/learned"); act.decir("sabe", sabido()); return }
        val ruta = sabe.firstOrNull { it.key == id }?.forget ?: return
        val r = Runnable { olvidos.remove(id); sabe = sabe.filter { it.key != id }; borra(ruta) }
        olvidos[id] = r
        act.espera.postDelayed(r, Puente.ESPERA_MS)
    }

    fun recuerda(id: String) { olvidos.remove(id)?.let { act.espera.removeCallbacks(it) } }

    /** Al salir de la pantalla: lo que esperaba su «Deshacer» se pide ya. */
    fun pausa() { Gasto.alCambiar = null; olvidos.values.toList().forEach { act.espera.removeCallbacks(it); it.run() } }

    private fun borra(ruta: String) = HubClient.request("DELETE", ruta) { r ->
        if (!r.ok) act.decir("aviso", "No pude olvidarlo. ${HubClient.explain(r)}")
        // hub 0.34: al olvidar todo dice qué copias de respaldo quedan en la PC (no se borran solas)
        else PageData.dicho(r.body)?.let { act.decir("olvidado", it) }
        pideSabido()
    }

    // ---------------------------------------------------------------- contactos prioritarios

    /** [nombre] vacío: solo leerlos. */
    fun prioritarios(nombre: String, agregar: Boolean) {
        if (HubClient.token.isEmpty()) { act.decir("vips", JSONObject().put("e", "Falta conectar con su PC.")); return }
        fun lee() = HubClient.get("/contacts/priority") { r ->
            val l = if (r.ok) runCatching { JSONObject(r.body).getJSONArray("items") }.getOrNull() else null
            act.decir("vips", if (l != null) JSONObject().put("l", l) else JSONObject().put("e", "No pude leerlos. ¿Está encendido el hub?"))
        }
        if (nombre.isBlank()) { lee(); return }
        HubClient.post(if (agregar) "/contacts/priority" else "/contacts/priority/remove", JSONObject().put("name", nombre).toString()) { r ->
            if (!r.ok) act.decir("aviso", "No pude guardarlo. ¿Está encendido el hub?")
            lee()
        }
    }
}
