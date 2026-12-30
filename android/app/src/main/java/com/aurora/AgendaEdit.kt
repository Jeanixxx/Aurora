package com.aurora

import org.json.JSONArray
import org.json.JSONObject

/**
 * Un cambio a la agenda hecho en la pantalla. Usa el mismo vocabulario que /sync del hub (op, kind, id, data), así el mismo
 * cambio sirve para: verse al instante en la pantalla, mandarse por su ruta si hay conexión o quedarse en fila si no la hay.
 * Sin Android: se prueba en la JVM.
 */
data class Change(val op: String, val kind: String, val id: Int, val data: Map<String, Any?> = emptyMap()) {
    fun str(k: String) = data[k] as? String
    fun int(k: String) = (data[k] as? Number)?.toInt()
    fun flag(k: String) = data[k] == true
    fun with(k: String, v: Any?) = copy(data = data + (k to v))

    /** ¿Mueve una alarma? (crear, cambiar hora, hecho, borrar un recordatorio o un pendiente con hora). */
    val touchesAlarms get() = kind != "note" || op == "to_task"

    companion object {
        const val REMINDER = "reminder"
        const val TASK = "task"
        const val NOTE = "note"
        fun kindOf(i: Item) = if (i.isReminder) REMINDER else TASK
    }
}

object AgendaEdit {
    private fun kind(c: Change) = if (c.kind == Change.REMINDER) Item.Kind.REMINDER else Item.Kind.TASK

    /** Cómo queda la agenda con el cambio, antes de que conteste el hub. [now]: AAAA-MM-DDTHH:MM:SS local. */
    fun apply(s: AgendaState, c: Change, now: String): AgendaState {
        if (c.kind == Change.NOTE) return applyNote(s, c, now)
        val k = kind(c)
        fun mine(i: Item) = i.kind == k && i.id == c.id
        fun edit(f: (Item) -> Item) = s.copy(items = s.items.map { if (mine(it) && it.occurrence == 0) f(it) else it })
        return when (c.op) {
            "add" -> s.copy(items = s.items + Item(
                c.id, k, c.str("text").orEmpty(), c.str("day"), if (c.str("day") == null) null else c.str("time"), c.int("dur") ?: 0,
                c.str("note").orEmpty(), repeat = c.str("repeat"), top = c.flag("top"), updatedAt = now, list = c.str("list"),
                qty = c.str("qty").orEmpty(), aisle = c.str("aisle").orEmpty(), store = c.str("tienda").orEmpty()))
            "reschedule", "schedule" -> s.copy(items = s.items.filter { !(mine(it) && it.occurrence > 0) }.map {
                if (!mine(it)) it else {
                    val day = c.str("day")
                    val time = if (day == null) null else c.str("time") ?: if (c.data.containsKey("time")) null else it.time
                    it.copy(day = day, time = time, dur = c.int("dur") ?: it.dur, late = false, done = if (it.isReminder) false else it.done,
                            updatedAt = now, suggested = false)   // 0.35: la fecha que elige la persona ya no es una sugerencia
                }
            })
            "complete" -> edit { it.copy(done = true, late = false, updatedAt = now) }
            "reopen" -> edit { it.copy(done = false, updatedAt = now) }
            "status" -> edit {
                when (c.str("status")) {
                    "done" -> it.copy(status = Item.Status.DONE, doneAt = now, updatedAt = now)
                    "doing" -> it.copy(status = Item.Status.DOING, doneAt = null, updatedAt = now)
                    else -> it.copy(status = Item.Status.TODO, doneAt = null, updatedAt = now)
                }
            }
            "top" -> edit { it.copy(top = c.flag("on"), updatedAt = now) }
            // 0.27: compras: cantidad, pasillo o tienda (sin la llave: se queda; "": se quita)
            "shop" -> edit { it.copy(qty = c.str("qty") ?: it.qty, aisle = c.str("aisle") ?: it.aisle, store = c.str("tienda") ?: it.store, updatedAt = now) }
            "delete" -> s.copy(items = s.items.filter { !mine(it) })
            else -> s
        }
    }

    private fun applyNote(s: AgendaState, c: Change, now: String): AgendaState = when (c.op) {
        "add" -> s.copy(notes = listOf(Note(c.id, c.str("text").orEmpty(), now, updatedAt = now)) + s.notes)
        "pin" -> s.copy(notes = s.notes.map { if (it.id == c.id) it.copy(pin = c.flag("on"), updatedAt = now) else it })
        "delete" -> s.copy(notes = s.notes.filter { it.id != c.id })
        "move" -> {   // 0.26: la nota queda justo antes de «before» (sin «before», al final)
            val n = s.note(c.id)
            if (n == null) s else {
                val rest = s.notes.filter { it.id != c.id }
                val at = c.int("before")?.let { b -> rest.indexOfFirst { it.id == b } }?.takeIf { it >= 0 } ?: rest.size
                s.copy(notes = rest.take(at) + n.copy(updatedAt = now) + rest.drop(at))
            }
        }
        "to_task" -> {
            val n = s.note(c.id)
            if (n == null) s else s.copy(notes = s.notes.filter { it.id != c.id },
                                         items = s.items + Item(c.int("tmp") ?: -c.id, Item.Kind.TASK, n.text.take(300), updatedAt = now))
        }
        else -> s
    }

    /** La ruta del hub para hacerlo con conexión: (método, ruta, cuerpo JSON o null). */
    fun request(c: Change): Triple<String, String, String?> {
        val body = JSONObject()
        fun put(vararg keys: String) = keys.forEach { k -> if (c.data.containsKey(k)) body.put(k, c.data[k] ?: JSONObject.NULL) }
        return when (c.kind to c.op) {
            Change.REMINDER to "add" -> { put("text", "day", "time", "dur", "note", "repeat", "confirm_early"); Triple("POST", "/reminders", body.toString()) }
            Change.REMINDER to "reschedule" -> { put("day", "time", "dur", "confirm_early"); Triple("POST", "/reminders/${c.id}/reschedule", body.toString()) }
            Change.REMINDER to "complete" -> Triple("POST", "/reminders/${c.id}/complete", "{}")
            Change.REMINDER to "reopen" -> Triple("POST", "/reminders/${c.id}/reopen", "{}")
            Change.REMINDER to "delete" -> Triple("DELETE", "/reminders/${c.id}", null)
            Change.TASK to "add" -> { put("text", "day", "time", "dur", "note", "top", "confirm_early", "list", "qty", "aisle", "tienda"); Triple("POST", "/tasks", body.toString()) }
            Change.TASK to "shop" -> { put("qty", "aisle", "tienda"); Triple("POST", "/tasks/${c.id}/shop", body.toString()) }
            Change.TASK to "schedule" -> { put("day", "time", "dur", "confirm_early"); if (!body.has("day")) body.put("day", JSONObject.NULL); Triple("POST", "/tasks/${c.id}/schedule", body.toString()) }
            Change.TASK to "status" -> { put("status"); Triple("POST", "/tasks/${c.id}/status", body.toString()) }
            Change.TASK to "top" -> { put("on"); Triple("POST", "/tasks/${c.id}/top", body.toString()) }
            Change.TASK to "delete" -> Triple("DELETE", "/tasks/${c.id}", null)
            Change.NOTE to "add" -> { put("text"); Triple("POST", "/notes", body.toString()) }
            Change.NOTE to "pin" -> { put("on"); Triple("POST", "/notes/${c.id}/pin", body.toString()) }
            Change.NOTE to "delete" -> Triple("DELETE", "/notes/${c.id}", null)
            Change.NOTE to "to_task" -> Triple("POST", "/notes/${c.id}/to-task", "{}")
            Change.NOTE to "move" -> { body.put("before", c.int("before") ?: JSONObject.NULL); Triple("POST", "/notes/${c.id}/move", body.toString()) }
            else -> Triple("GET", "/ping", null)
        }
    }

    /** Lo que deshace el cambio, según cómo estaba antes. Lista vacía: no se puede deshacer (ya pasó por el hub). */
    fun inverse(before: AgendaState, c: Change): List<Change> {
        if (c.kind == Change.NOTE) {
            val n = before.note(c.id) ?: return emptyList()
            return when (c.op) {
                "pin" -> listOf(c.with("on", n.pin))
                // volver a ponerla antes de la que tenía debajo (o al final, si era la última)
                "move" -> listOf(c.with("before", before.notes.getOrNull(before.notes.indexOfFirst { it.id == c.id } + 1)?.id))
                else -> emptyList()
            }
        }
        val i = before.find(kind(c), c.id) ?: return emptyList()
        return when (c.op) {
            "reschedule" -> listOf(Change("reschedule", c.kind, c.id, mapOf("day" to i.day, "time" to i.time, "confirm_early" to true) + duraba(i, c)))
            "schedule" -> listOf(Change("schedule", c.kind, c.id, mapOf("day" to i.day, "time" to i.time, "confirm_early" to true) + duraba(i, c)))
            "complete" -> listOf(Change("reopen", c.kind, c.id))
            "reopen" -> listOf(Change("complete", c.kind, c.id))
            "status" -> listOf(c.with("status", when (i.status) { Item.Status.DOING -> "doing"; Item.Status.DONE -> "done"; else -> "todo" }))
            "top" -> listOf(c.with("on", i.top))
            "shop" -> listOf(Change("shop", c.kind, c.id, c.data.keys.associateWith { k ->
                when (k) { "qty" -> i.qty; "aisle" -> i.aisle; "tienda" -> i.store; else -> null } }))
            else -> emptyList()
        }
    }

    /** 0.35: cuánto duraba, si el cambio lo tocó. El hub no sabe borrar una duración: sin ella regresa a 30 min, que es como se dibuja. */
    private fun duraba(i: Item, c: Change): Map<String, Any?> = if (i.dur > 0 || c.int("dur") != null) mapOf("dur" to i.minutes) else emptyMap()

    /**
     * 0.32: el número definitivo de algo que se creó aquí con número provisional, buscándolo entre lo que ahora dice el hub y antes no
     * estaba. Sirve para deshacer algo recién creado. null si el hub aún no lo enseña.
     */
    fun created(before: AgendaState, now: AgendaState, c: Change): Int? {
        val text = c.str("text").orEmpty()
        if (c.kind == Change.NOTE) {
            val old = before.notes.map { it.id }.toSet()
            val fresh = now.notes.filter { it.id > 0 && it.id !in old }
            return (fresh.firstOrNull { it.text == text } ?: fresh.singleOrNull())?.id
        }
        val old = before.items.filter { it.kind == kind(c) }.map { it.id }.toSet()
        val fresh = now.items.filter { it.kind == kind(c) && it.id > 0 && it.occurrence == 0 && it.id !in old }
        return (fresh.firstOrNull { it.title == text } ?: fresh.singleOrNull())?.id
    }

    /** El cambio que pide la persona, revisado con las reglas de la agenda. null = se puede; si no, el aviso. */
    fun problem(s: AgendaState, c: Change, today: String): String? {
        if (c.kind == Change.REMINDER && (c.op == "add" || c.op == "reschedule") && (c.str("day") == null || c.str("time") == null))
            return "Un recordatorio necesita hora para sonar."
        if (c.kind != Change.TASK) return null
        val i = s.find(Item.Kind.TASK, c.id) ?: return null
        if (c.op == "status" && c.str("status") == "doing") return Agenda.canStart(s.items, i)
        if (c.op == "top" && c.flag("on")) return Agenda.canTop(s.items, i, today)
        return null
    }

    /** La hora pide confirmación si es de 0 a 5 y no es la que ya tenía (la misma regla del hub). */
    fun needsEarlyConfirm(s: AgendaState, c: Change): String? {
        if (c.flag("confirm_early")) return null
        val time = c.str("time") ?: return null
        if (c.str("day") == null || Agenda.mins(time) >= 6 * 60) return null
        val before = if (c.kind == Change.NOTE) null else s.find(kind(c), c.id)
        return if (before?.time == time) null else time
    }

    /** Las alarmas que el teléfono debe tener según la agenda local (sin conexión): recordatorios y pendientes con hora. */
    fun alarms(s: AgendaState, now: String, untilDay: String): List<AlarmPlan.Item> = s.items.filter {
        it.day != null && it.time != null && !it.isDone && !it.late && !it.suggested && it.day <= untilDay   // 0.35: lo que solo sugirió Aurora no suena
    }.map {
        AlarmPlan.Item(if (it.isReminder) it.id else TASK_ALARM + it.id, "${it.day}T${it.time}:00", it.title)
    }.filter { it.due > now }

    const val TASK_ALARM = 1_000_000_000   // igual que en el hub (store.TASK_ALARM)
}

/**
 * Los cambios hechos sin conexión, en orden, con número (seq) para que el hub no los aplique dos veces y la hora en que se
 * hicieron (gana lo más reciente si chocan). [base]: cuándo había cambiado la cosa la última vez que el teléfono la vio.
 */
class SyncQueue(entries: List<Entry> = emptyList()) {
    data class Entry(val seq: Long, val at: String, val change: Change, val base: String?)

    private val list = entries.toMutableList()
    val entries: List<Entry> get() = list.toList()
    val size get() = list.size
    fun isEmpty() = list.isEmpty()

    fun add(e: Entry) { list.add(e) }

    /** Quita los que el hub ya aplicó. */
    fun drop(seqs: Set<Long>) { list.removeAll { it.seq in seqs } }

    /** Los cambios que van en el próximo envío: a lo mucho [PER_BATCH] (una fila muy larga se manda en partes). */
    fun next(): List<Entry> = list.take(PER_BATCH)

    fun batch(device: String, entries: List<Entry> = list): String {
        val ops = JSONArray()
        entries.forEach { e ->
            val data = JSONObject()
            e.change.data.forEach { (k, v) -> data.put(k, v ?: JSONObject.NULL) }
            ops.put(JSONObject().put("seq", e.seq).put("at", e.at).put("op", e.change.op).put("kind", e.change.kind)
                .put("id", e.change.id).put("base", e.base ?: JSONObject.NULL).put("data", data))
        }
        return JSONObject().put("device", device).put("ops", ops).toString()
    }

    fun write(): String = JSONObject().put("v", 1).put("ops", JSONObject(batch("x")).getJSONArray("ops")).toString()

    companion object {
        /** 200 cambios por envío: cabe de sobra en el límite del hub aunque sean notas largas (antes, con más de 500 se atoraba). */
        const val PER_BATCH = 200

        fun read(body: String?): SyncQueue {
            val o = body?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return SyncQueue()
            val a = o.optJSONArray("ops") ?: return SyncQueue()
            return SyncQueue((0 until a.length()).mapNotNull { i ->
                val j = a.optJSONObject(i) ?: return@mapNotNull null
                runCatching {
                    val d = j.optJSONObject("data") ?: JSONObject()
                    val data = d.keys().asSequence().associateWith { k -> if (d.isNull(k)) null else d.get(k) }
                    Entry(j.getLong("seq"), j.optString("at"), Change(j.getString("op"), j.getString("kind"), j.getInt("id"), data),
                          if (j.isNull("base")) null else j.optString("base"))
                }.getOrNull()
            })
        }

        /** Los números de cambio que el hub contestó (aplicados o rechazados para siempre: no se reenvían). */
        fun answered(body: String): Set<Long> {
            val a = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return emptySet()
            return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.takeIf { o -> o.has("seq") && !o.isNull("seq") }?.optLong("seq") }.toSet()
        }
    }
}
