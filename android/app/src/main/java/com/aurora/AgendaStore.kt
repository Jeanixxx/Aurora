package com.aurora

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * La agenda que ven las cuatro ventanas, con copia en el teléfono para verla y cambiarla sin conexión (0.24).
 *
 * - [server]: lo último que dijo el hub (se guarda en el teléfono).
 * - Cada cambio de la pantalla se ve al instante (se aplica encima de [server]) y luego va a su ruta del hub.
 * - Sin conexión el cambio queda en una fila guardada ([SyncQueue]); al volver la conexión se manda junto a /sync. Si algo
 *   chocó con lo de la PC, el hub contesta una pregunta y Aurora la hace en el chat.
 * - Las alarmas se acomodan en el teléfono aunque no haya conexión (suenan igual).
 *
 * Todo se toca desde el hilo principal; la red va en hilos aparte.
 */
object AgendaStore {
    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private const val PREFS = "aurora"
    private const val CACHE = "agenda_cache"
    private const val QUEUE = "agenda_queue"
    private const val RETRY_MS = 20_000L
    private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")

    class Pending internal constructor(val change: Change, val before: AgendaState) {
        enum class Stage { DELAYED, SENDING, SENT, QUEUED }
        var stage = Stage.SENDING
        // 0.35.2: cuándo lo hiciste, no cuándo entró a la fila: si el hub sí lo recibió y solo se perdió la respuesta, al repetirlo ve que
        // lo suyo es más nuevo y no lo aplica dos veces (un recordatorio que se repite se saltaba un día)
        val at = nowIso()
        var seq = 0L
        var after = Int.MAX_VALUE   // número de la actualización tras la cual ya está en lo que dice el hub
        internal var timer: Runnable? = null
    }

    private var server = AgendaState()
    private val local = mutableListOf<Pending>()
    private var queue = SyncQueue()
    private var device = ""
    private var started = 0       // actualizaciones pedidas
    private var applied = 0       // la más nueva ya aplicada (una vieja que llega tarde no pisa a la nueva)
    private var flushing = false
    private var oldHubWarned = false

    var state = AgendaState()
        private set

    /** 0.26: cosas que parecen apuntadas dos veces (las encuentra el hub 0.27; con un hub anterior, ninguna). */
    var pairs: List<DupPair> = emptyList()
        private set
    /** 0.27: «lo de siempre» de la lista de compras (del hub; un hub viejo no las tiene y la lista queda vacía). */
    var suggestions: List<Suggestion> = emptyList()
        private set
    /** Falso cuando el último intento no llegó al hub (sin red, Tailscale apagado o PC dormida). */
    var online = true
        private set
    val queued get() = queue.size

    private val listeners = mutableListOf<() -> Unit>()
    /** Avisos para la persona (regla rota, hub que dijo que no). */
    var onError: ((String) -> Unit)? = null
    /** El hub pregunta algo al reconectar (cambios que chocaron): va al chat como mensaje de Aurora. */
    var onQuestion: ((String) -> Unit)? = null

    fun listen(f: () -> Unit) { listeners.add(f) }
    fun unlisten(f: () -> Unit) { listeners.remove(f) }

    fun nowIso(): String = LocalDateTime.now().format(ISO)
    fun today(): String = LocalDate.now().toString()

    private fun prefs() = app!!.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Se llama al abrir la pantalla: lee la copia guardada y la fila de cambios pendientes. */
    fun load(ctx: Context) {
        if (app != null) return
        app = ctx.applicationContext
        val p = prefs()
        device = p.getString("agenda_device", null) ?: UUID.randomUUID().toString().take(12).also { p.edit().putString("agenda_device", it).apply() }
        server = Agenda.read(p.getString(CACHE, null)) ?: AgendaState()
        queue = SyncQueue.read(p.getString(QUEUE, null))
        queue.entries.forEach { e -> local.add(Pending(e.change, server).apply { stage = Pending.Stage.QUEUED; seq = e.seq }) }
        render()
    }

    fun newTmpId(): Int {
        val p = prefs()
        val next = p.getInt("agenda_tmp", 0) - 1
        p.edit().putInt("agenda_tmp", if (next < -1_000_000) -1 else next).apply()
        return next
    }

    private fun nextSeq(): Long {
        val p = prefs()
        val next = p.getLong("agenda_seq", 0) + 1
        p.edit().putLong("agenda_seq", next).apply()
        return next
    }

    private fun render() {
        val now = nowIso()
        state = local.fold(server) { s, p -> AgendaEdit.apply(s, p.change, now) }
        listeners.toList().forEach { it() }
    }

    private fun save() {
        app ?: return
        prefs().edit().putString(CACHE, Agenda.write(server)).putString(QUEUE, queue.write()).apply()
    }

    // ---------------------------------------------------------------- leer del hub

    /** Pide /board y /notes. [then] corre en el hilo principal cuando llegó (aunque haya fallado). */
    fun refresh(then: (() -> Unit)? = null) {
        if (app == null || HubClient.token.isEmpty()) { then?.invoke(); return }
        val ticket = ++started
        Thread {
            val b = HubClient.call("GET", "/board?days=120", readTimeout = 20000)
            val n = if (b.ok) HubClient.call("GET", "/notes", readTimeout = 20000) else null
            val d = if (b.ok) HubClient.call("GET", "/duplicates", readTimeout = 20000) else null
            val g = if (b.ok) HubClient.call("GET", "/compras/sugerencias", readTimeout = 20000) else null
            main.post {
                if (b.ok && ticket > applied) {
                    applied = ticket
                    online = true
                    val fresh = Agenda.parse(b.body, if (n?.ok == true) n.body else null)
                    server = if (n?.ok == true) fresh else fresh.copy(notes = server.notes)
                    if (d != null) pairs = if (d.ok) Duplicates.parse(d.body) else emptyList()
                    if (g != null) suggestions = if (g.ok) Shopping.suggestions(g.body) else emptyList()
                    local.removeAll { it.stage == Pending.Stage.SENT && it.after < ticket }
                    save()
                    if (!dropUnwanted()) render()
                    if (!queue.isEmpty()) flush()
                } else if (!b.ok && b.code == 0) {
                    online = false
                    render()
                    scheduleFlush()   // 0.32: antes, abrirla sin conexión no volvía a intentar hasta abrirla otra vez
                }
                then?.invoke()
            }
        }.start()
    }

    // ---------------------------------------------------------------- cambiar

    /**
     * Hace un cambio: se ve al instante y va al hub (o a la fila si no hay conexión). [delay]: se manda hasta después
     * (borrar con «Deshacer»: si lo deshaces antes, nunca sale del teléfono). Devuelve el pendiente para poder deshacerlo.
     */
    fun act(change: Change, delay: Long = 0): Pending {
        val p = Pending(change, state)
        local.add(p)
        render()
        if (delay > 0) {
            p.stage = Pending.Stage.DELAYED
            p.timer = Runnable { p.timer = null; send(p) }.also { main.postDelayed(it, delay) }
        } else send(p)
        return p
    }

    /** «Deshacer»: si aún no salió, se cancela; si ya salió, se manda lo contrario. */
    fun undo(p: Pending) {
        if (p.stage == Pending.Stage.DELAYED) {
            p.timer?.let { main.removeCallbacks(it) }
            local.remove(p)
            render()
            return
        }
        if (p.stage == Pending.Stage.QUEUED && p.seq > 0 && !(flushing && p.change.op == "add")) {   // sigue en el teléfono: basta con sacarlo de la fila
            queue.drop(setOf(p.seq)); local.remove(p); save(); render(); applyLocalAlarms(); return
        }
        // 0.32: algo recién creado que ya salió: se borra en cuanto el hub diga qué número le dio
        if (p.change.op == "add") { local.remove(p); unwanted.add(p to System.currentTimeMillis() + UNWANTED_MS); if (!dropUnwanted()) render(); return }
        AgendaEdit.inverse(p.before, p.change).forEach { act(it) }
    }

    /** 0.32: lo que se creó y se deshizo antes de conocer su número definitivo, y hasta cuándo se le busca. */
    private val unwanted = mutableListOf<Pair<Pending, Long>>()
    private const val UNWANTED_MS = 60_000L   // después de un minuto, algo parecido ya sería otra cosa que sí quieres

    private fun dropUnwanted(): Boolean {
        unwanted.removeAll { it.second < System.currentTimeMillis() }
        val ready = unwanted.mapNotNull { u -> AgendaEdit.created(u.first.before, server, u.first.change)?.let { u to it } }
        ready.forEach { (u, id) -> unwanted.remove(u); act(Change("delete", u.first.change.kind, id)) }
        return ready.isNotEmpty()
    }

    /** Al salir de la pantalla: lo que esperaba su «Deshacer» se manda ya. */
    fun sendDelayed() {
        local.filter { it.stage == Pending.Stage.DELAYED }.forEach { p ->
            p.timer?.let { main.removeCallbacks(it) }
            p.timer = null
            send(p)
        }
    }

    private fun send(p: Pending) {
        // lo creado sin conexión (id temporal) y todo lo que viene detrás de la fila va por la fila, para no cambiar el orden
        if (p.change.id < 0 || !queue.isEmpty()) { enqueue(p); return }
        p.stage = Pending.Stage.SENDING
        val (method, path, body) = AgendaEdit.request(p.change)
        Thread {
            val r = HubClient.call(method, path, body, readTimeout = 20000)
            main.post { answered(p, r) }
        }.start()
    }

    private fun answered(p: Pending, r: Resp) {
        when {
            r.ok -> {
                online = true
                p.stage = Pending.Stage.SENT
                p.after = started
                if (p.change.touchesAlarms) syncAlarms()
                refresh()
            }
            r.code == 0 -> { online = false; enqueue(p) }   // no llegó al hub: se queda en el teléfono
            else -> {
                local.remove(p)
                render()
                onError?.invoke(reason(r))
                refresh()
            }
        }
    }

    /** Texto para la persona de un «no» del hub (regla, madrugada, algo que ya no existe, hub viejo). */
    fun reason(r: Resp): String {
        val detail = runCatching { JSONObject(r.body).opt("detail") }.getOrNull()
        val msg = (detail as? JSONObject)?.optString("message")?.takeIf { it.isNotEmpty() }
        return when {
            msg != null -> msg
            r.code == 404 && r.body.contains("Not Found") -> "El hub no conoce este cambio. Actualízalo (actualizar.ps1)."
            r.code == 404 -> "Ya no existe en el hub."
            r.code == 422 -> "El hub no aceptó ese cambio."
            else -> HubClient.explain(r)
        }
    }

    private fun enqueue(p: Pending) {
        p.stage = Pending.Stage.QUEUED
        val base = when (p.change.kind) {
            Change.NOTE -> server.note(p.change.id)?.updatedAt
            Change.REMINDER -> server.find(Item.Kind.REMINDER, p.change.id)?.updatedAt
            else -> server.find(Item.Kind.TASK, p.change.id)?.updatedAt
        }
        p.seq = nextSeq()
        queue.add(SyncQueue.Entry(p.seq, p.at, p.change, base))
        save()
        render()
        if (p.change.touchesAlarms) applyLocalAlarms()
        scheduleFlush(soon = true)
    }

    /** Sin conexión: manda la fila o, si no hay nada que mandar, pregunta otra vez (solo con la pantalla abierta). */
    private val retry = Runnable { if (!queue.isEmpty()) flush() else if (MainActivity.visible) refresh() }

    private fun scheduleFlush(soon: Boolean = false) {
        main.removeCallbacks(retry)
        if (!queue.isEmpty() || !online) main.postDelayed(retry, if (!online) RETRY_MS else if (soon) 800L else 5_000L)
    }

    /** Manda la fila de cambios hechos sin conexión. */
    fun flush() {
        if (app == null || queue.isEmpty() || flushing || HubClient.token.isEmpty()) return
        flushing = true
        val part = queue.next()
        val sent = part.map { it.seq }.toSet()
        val body = queue.batch(device, part)
        Thread {
            val r = HubClient.call("POST", "/sync", body, readTimeout = 30000)
            main.post {
                flushing = false
                when {
                    r.ok -> {
                        online = true
                        val done = SyncQueue.answered(r.body).intersect(sent)
                        queue.drop(done)
                        local.filter { it.stage == Pending.Stage.QUEUED && it.seq in done }.forEach { it.stage = Pending.Stage.SENT; it.after = started }
                        save()
                        runCatching { JSONObject(r.body).optString("question") }.getOrNull()?.takeIf { it.isNotBlank() }?.let { q -> onQuestion?.invoke(q) }
                        syncAlarms()
                        refresh()
                        if (!queue.isEmpty()) { scheduleFlush(soon = true); return@post }   // quedaba más fila: la siguiente parte ya
                    }
                    r.code == 0 -> {
                        online = false
                        // se deshizo mientras se mandaba y no llegó: basta con sacarlo de la fila
                        val gone = unwanted.filter { u -> queue.entries.any { it.seq == u.first.seq } }
                        queue.drop(gone.map { it.first.seq }.toSet()); unwanted.removeAll(gone); save(); render()
                    }
                    r.code == 404 && !oldHubWarned -> { oldHubWarned = true; onError?.invoke("Tu hub aún no recibe lo hecho sin conexión: actualízalo y lo mando.") }
                }
                scheduleFlush()
            }
        }.start()
    }

    // ---------------------------------------------------------------- 0.26: pares repetidos e historial (solo con conexión)

    /** Resuelve un par: quedarse con [keep] (borra el otro en el hub) o, sin él, «son distintos». [done] recibe el error o null. */
    fun resolve(pair: DupPair, keep: DupSide?, done: (String?) -> Unit) {
        if (app == null || HubClient.token.isEmpty()) { done("Sin conexión con el hub."); return }
        Thread {
            val r = HubClient.call("POST", "/duplicates/resolve", Duplicates.resolve(pair, keep), readTimeout = 20000)
            main.post {
                if (r.ok) { pairs = pairs.filter { it.key != pair.key }; render(); syncAlarms(); refresh(); done(null) }
                else done(if (r.code == 0) "Sin conexión: inténtalo cuando vuelva." else reason(r))
            }
        }.start()
    }

    /**
     * 0.27: «Limpiar»: lo ya comprado sale de la lista (en el hub no se borra: queda para «lo de siempre» y el historial).
     * Solo con conexión. [done] recibe el error o null.
     */
    fun clearBought(done: (String?) -> Unit) {
        if (app == null || HubClient.token.isEmpty()) { done("Sin conexión con el hub."); return }
        Thread {
            val r = HubClient.call("POST", "/compras/limpiar", "{}", readTimeout = 20000)
            main.post {
                if (r.ok) { refresh(); done(null) }
                else done(if (r.code == 0) "Sin conexión: inténtalo cuando vuelva." else reason(r))
            }
        }.start()
    }

    /** Lo que le pasó a una cosa (creada, movida, hecha…), del hub. [done] recibe las líneas o el error. */
    fun history(kind: String, id: Int, done: (List<String>?, String?) -> Unit) {
        if (id < 0) { done(emptyList(), null); return }   // creada sin conexión: aún no tiene historial en el hub
        Thread {
            val r = HubClient.call("GET", "/history/$kind/$id", readTimeout = 20000)
            val lines = if (r.ok) History.lines(r.body) else null
            main.post { if (lines != null) done(lines, null) else done(null, if (r.code == 0) "Sin conexión: el historial vive en el hub." else reason(r)) }
        }.start()
    }

    // ---------------------------------------------------------------- alarmas

    /** Con conexión: las alarmas salen del hub (como siempre). */
    private fun syncAlarms() {
        val ctx = app ?: return
        Thread { runCatching { PhoneAlarms.sync(ctx) } }.start()
    }

    /** Sin conexión: las alarmas se acomodan con lo que hay en el teléfono, para que sigan sonando. */
    private fun applyLocalAlarms() {
        val ctx = app ?: return
        val wanted = AgendaEdit.alarms(state, nowIso(), Agenda.add(today(), 7))
        Thread { runCatching { PhoneAlarms.local(ctx, wanted) } }.start()
    }
}
