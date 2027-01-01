package com.aurora

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

/**
 * La agenda nueva (0.24): un solo tipo de cosa para el calendario, los recordatorios y los pendientes, como en el prototipo.
 * Todo aquí es lógica pura (sin vistas): se prueba en la JVM. Cómo se ve cada cosa lo decide la interfaz (assets/interfaz).
 */
data class Item(
    val id: Int,
    val kind: Kind,
    val title: String,
    val day: String? = null,          // AAAA-MM-DD; null = sin fecha (solo pendientes)
    val time: String? = null,         // HH:MM; null = sin hora (solo pendientes)
    val dur: Int = 0,                 // minutos; 0 = 30 al dibujarlo
    val note: String = "",
    val done: Boolean = false,        // recordatorio marcado hecho
    val repeat: String? = null,       // daily, weekdays, weekly, biweekly, monthly:N
    val late: Boolean = false,        // el hub lo tiene como «vencido sin hacer»
    val status: Status = Status.TODO, // pendiente
    val doneAt: String? = null,
    val top: Boolean = false,         // en «Mis 3 de hoy»
    val updatedAt: String? = null,    // para resolver choques al reconectar
    val occurrence: Int = 0,          // >0: otra vez de un recordatorio que se repite (solo se ve en el calendario)
    val list: String? = null,         // 0.26: «compras» = pendiente de la lista de compras
    val qty: String = "",             // 0.27: compras: «2 kg», «3»
    val aisle: String = "",           // 0.27: compras: el pasillo (lo pone el hub; vacío = aún sin pasillo)
    val store: String = "",           // 0.27: compras: la tienda, si se dijo
    val suggested: Boolean = false,   // 0.35: el día y la hora los propuso Aurora; al moverlo la persona, ya son suyos
    val step: Paso? = null,           // 0.35: lo que Aurora dejó listo para hacerlo de un toque
) {
    /** EVENT (0.26): una cita del calendario del teléfono. Solo se ve (Hoy, Calendario); no se mueve ni se marca desde aquí. */
    enum class Kind { REMINDER, TASK, EVENT }
    enum class Status { TODO, DOING, DONE }

    val isReminder get() = kind == Kind.REMINDER
    val isTask get() = kind == Kind.TASK
    val isEvent get() = kind == Kind.EVENT
    val isShopping get() = list == "compras"
    /** Llave única en la pantalla: el mismo recordatorio que se repite aparece varias veces en el calendario. */
    val key get() = (when (kind) { Kind.REMINDER -> "r"; Kind.TASK -> "t"; Kind.EVENT -> "e" }) + id + (if (occurrence > 0) "@$day" else "")
    val isDone get() = if (isTask) status == Status.DONE else done
    val minutes get() = if (dur > 0) dur else 30
}

data class Note(val id: Int, val text: String, val createdAt: String = "", val pin: Boolean = false, val updatedAt: String? = null) {
    val key get() = "n$id"
}

/** Lo que muestra la agenda. [today]: el día de hoy según el teléfono (AAAA-MM-DD). */
data class AgendaState(val items: List<Item> = emptyList(), val notes: List<Note> = emptyList(), val loaded: Boolean = false) {
    fun reminders() = items.filter { it.isReminder }
    fun tasks() = items.filter { it.isTask }
    fun find(kind: Item.Kind, id: Int) = items.firstOrNull { it.kind == kind && it.id == id && it.occurrence == 0 }
    fun note(id: Int) = notes.firstOrNull { it.id == id }
}

/** Cómo se ve una cosa: el color de su tipo. Vencido es derivado (recordatorio sin marcar cuya hora pasó), no se guarda. */
enum class Tone { OVERDUE, REMINDER, TASK, EVENT }

object Agenda {
    const val WIP = 3
    const val TOP = 3

    // ---------------------------------------------------------------- horas y fechas

    fun mins(t: String): Int = (t.substring(0, 2).toIntOrNull() ?: 0) * 60 + (t.substring(3, 5).toIntOrNull() ?: 0)

    private val ES = Locale("es", "MX")
    private val DS = listOf("dom", "lun", "mar", "mié", "jue", "vie", "sáb")
    private val MN = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")

    fun date(s: String): LocalDate = LocalDate.parse(s)
    fun add(s: String, days: Int) = date(s).plusDays(days.toLong()).toString()
    private fun dow(s: String) = date(s).dayOfWeek.value % 7   // domingo = 0, como en el prototipo
    fun cap(t: String) = t.replaceFirstChar { it.uppercase(ES) }
    fun shortDate(s: String) = date(s).let { "${DS[dow(s)]} ${it.dayOfMonth} ${MN[it.monthValue - 1].take(3)}" }
    fun dayLabel(d: String, today: String) = when (d) {
        today -> "Hoy"; add(today, 1) -> "Mañana"; add(today, -1) -> "Ayer"; else -> shortDate(d)
    }
    fun noteDate(ts: String, today: String): String {
        if (ts.length < 10) return ""
        val d = ts.substring(0, 10)
        return when (d) { today -> "Hoy" + if (ts.length >= 16) " ${ts.substring(11, 16)}" else ""; add(today, -1) -> "Ayer"; else -> shortDate(d) }
    }
    fun repeatLabel(r: String?) = when {
        r == null -> null
        r == "daily" -> "Diario"; r == "weekdays" -> "Lun a vie"; r == "weekly" -> "Semanal"; r == "biweekly" -> "Cada 2 semanas"
        r.startsWith("monthly") -> "Mensual"; else -> r
    }

    // ---------------------------------------------------------------- reglas

    fun doing(items: List<Item>) = items.count { it.isTask && it.status == Item.Status.DOING }
    fun topList(items: List<Item>, today: String) =
        items.filter { it.isTask && it.top && (it.status != Item.Status.DONE || (it.doneAt ?: "").startsWith(today)) }

    /** null si se puede; si no, el aviso para el usuario (la misma regla que aplica el hub). */
    fun canStart(items: List<Item>, i: Item): String? =
        if (i.status != Item.Status.DOING && doing(items) >= WIP) "Ya tienes $WIP en curso. Termina uno antes de empezar otro." else null

    fun canTop(items: List<Item>, i: Item, today: String): String? =
        if (!i.top && topList(items, today).size >= TOP) "Ya tienes $TOP. Quita una para elegir otra." else null

    // ---------------------------------------------------------------- pendientes

    /** Pendientes de verdad: lo que no es de la lista de compras. */
    fun chores(items: List<Item>) = items.filter { it.isTask && !it.isShopping }

    fun column(items: List<Item>, status: Item.Status): List<Item> {
        val l = chores(items).filter { it.status == status }
        return if (status == Item.Status.DONE) l.sortedByDescending { it.doneAt ?: "" } else l.sortedBy { it.day ?: "9" }
    }

    // ---------------------------------------------------------------- lo que manda el hub

    private fun objects(a: JSONArray?) = (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) }
    private fun str(o: JSONObject, k: String) = if (o.isNull(k)) null else o.optString(k).takeIf { it.isNotEmpty() && it != "null" }
    private fun dayOf(s: String?) = s?.takeIf { it.length >= 10 && it[4] == '-' }?.substring(0, 10)
    private fun timeOf(s: String?) = s?.takeIf { it.length >= 5 && it[2] == ':' }?.substring(0, 5)

    private fun reminder(o: JSONObject, late: Boolean = false, done: Boolean = false): Item? {
        val due = str(o, "due") ?: return null
        if (!o.has("id") || due.length < 16 || due[10] != 'T') return null
        return Item(o.optInt("id"), Item.Kind.REMINDER, o.optString("text"), due.substring(0, 10), due.substring(11, 16),
                    dur = o.optInt("dur", 0), note = str(o, "note").orEmpty(), done = done || o.optBoolean("done"),
                    repeat = str(o, "repeat"), late = late, updatedAt = str(o, "updated_at"),
                    suggested = o.optBoolean("suggested"), step = Paso.de(o.optJSONObject("step")))
    }

    private fun task(o: JSONObject, column: Item.Status): Item? {
        if (!o.has("id")) return null
        val day = dayOf(str(o, "day"))
        val status = when (str(o, "status")) { "doing" -> Item.Status.DOING; "done" -> Item.Status.DONE; "todo" -> Item.Status.TODO; else -> column }
        return Item(o.optInt("id"), Item.Kind.TASK, o.optString("text"), day, if (day == null) null else timeOf(str(o, "time")),
                    dur = o.optInt("dur", 0), note = str(o, "note").orEmpty(), status = status, doneAt = str(o, "done_at"),
                    top = o.optBoolean("top"), updatedAt = str(o, "updated_at"), list = str(o, "list"),
                    qty = str(o, "qty").orEmpty(), aisle = str(o, "aisle").orEmpty(), store = str(o, "tienda").orEmpty(),
                    suggested = o.optBoolean("suggested"), step = Paso.de(o.optJSONObject("step")))
    }

    /** /board y /notes del hub. Un hub viejo (sin los campos de 0.24) sirve igual: lo que falta queda vacío. */
    fun parse(board: String?, notes: String?): AgendaState {
        val o = board?.let { runCatching { JSONObject(it) }.getOrNull() }
        val items = mutableListOf<Item>()
        if (o != null) {
            objects(o.optJSONArray("overdue")).mapNotNullTo(items) { reminder(it, late = true) }
            val seen = HashMap<Int, Int>()
            objects(o.optJSONArray("reminders")).mapNotNull { reminder(it) }.forEach { r ->
                val n = seen.merge(r.id, 1, Int::plus)!! - 1
                if (items.none { it.isReminder && it.id == r.id && it.occurrence == 0 } || n > 0) items.add(r.copy(occurrence = n))
            }
            objects(o.optJSONArray("done_reminders")).mapNotNullTo(items) { reminder(it, done = true) }
            val t = o.optJSONObject("tasks")
            objects(t?.optJSONArray("todo")).mapNotNullTo(items) { task(it, Item.Status.TODO) }
            objects(t?.optJSONArray("doing")).mapNotNullTo(items) { task(it, Item.Status.DOING) }
            objects(t?.optJSONArray("done")).mapNotNullTo(items) { task(it, Item.Status.DONE) }
        }
        return AgendaState(items.distinctBy { it.key }, parseNotes(notes), loaded = o != null)
    }

    fun parseNotes(body: String?): List<Note> {
        val o = body?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyList()
        val rich = o.optJSONArray("notes")
        if (rich != null) return objects(rich).filter { it.has("id") && it.has("text") }
            .map { Note(it.optInt("id"), it.optString("text"), str(it, "created_at").orEmpty(), it.optBoolean("pin"), str(it, "updated_at")) }
        // hub anterior: solo texto («14/12/2026: …»); sin id no se pueden fijar ni borrar desde aquí
        val a = o.optJSONArray("items") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
            .mapIndexed { i, t -> Note(-(i + 1), t) }.reversed()
    }

    // ---------------------------------------------------------------- copia en el teléfono (para verla sin conexión)

    fun write(s: AgendaState): String {
        val items = JSONArray()
        s.items.forEach { i ->
            items.put(JSONObject().put("id", i.id).put("k", if (i.isReminder) "r" else "t").put("title", i.title)
                .put("day", i.day ?: JSONObject.NULL).put("time", i.time ?: JSONObject.NULL).put("dur", i.dur).put("note", i.note)
                .put("done", i.done).put("repeat", i.repeat ?: JSONObject.NULL).put("late", i.late).put("status", i.status.name)
                .put("doneAt", i.doneAt ?: JSONObject.NULL).put("top", i.top).put("updatedAt", i.updatedAt ?: JSONObject.NULL)
                .put("occ", i.occurrence).put("list", i.list ?: JSONObject.NULL)
                .put("qty", i.qty).put("aisle", i.aisle).put("store", i.store)
                .put("suggested", i.suggested).put("step", i.step?.json() ?: JSONObject.NULL))
        }
        val notes = JSONArray()
        s.notes.forEach { n ->
            notes.put(JSONObject().put("id", n.id).put("text", n.text).put("createdAt", n.createdAt).put("pin", n.pin)
                .put("updatedAt", n.updatedAt ?: JSONObject.NULL))
        }
        return JSONObject().put("v", 1).put("items", items).put("notes", notes).toString()
    }

    fun read(body: String?): AgendaState? {
        val o = body?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        if (o.optInt("v") != 1) return null
        val items = objects(o.optJSONArray("items")).mapNotNull { j ->
            runCatching {
                Item(j.getInt("id"), if (j.getString("k") == "r") Item.Kind.REMINDER else Item.Kind.TASK, j.getString("title"),
                     str(j, "day"), str(j, "time"), j.optInt("dur"), j.optString("note"), j.optBoolean("done"), str(j, "repeat"),
                     j.optBoolean("late"), Item.Status.valueOf(j.optString("status", "TODO")), str(j, "doneAt"), j.optBoolean("top"),
                     str(j, "updatedAt"), j.optInt("occ"), str(j, "list"), j.optString("qty"), j.optString("aisle"), j.optString("store"),
                     j.optBoolean("suggested"), Paso.de(j.optJSONObject("step")))
            }.getOrNull()
        }
        val notes = objects(o.optJSONArray("notes")).mapNotNull { j ->
            runCatching { Note(j.getInt("id"), j.getString("text"), j.optString("createdAt"), j.optBoolean("pin"), str(j, "updatedAt")) }.getOrNull()
        }
        return AgendaState(items, notes, loaded = true)
    }
}
