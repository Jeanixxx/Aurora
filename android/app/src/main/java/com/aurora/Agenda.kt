package com.aurora

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * La agenda nueva (0.24): un solo tipo de cosa para el calendario, los recordatorios y los pendientes, como en el prototipo.
 * Todo aquí es lógica pura (sin vistas): se prueba en la JVM igual que ListDiff o Palette.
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
    const val MIN_SPAN = 540        // la línea del día muestra al menos 9 horas
    const val SNAP = 15             // al soltar en la línea de tiempo se ajusta a 15 min

    /** «a las 5», «en 10 min», «18:30», «5 pm»: un pendiente así es en realidad un recordatorio. */
    val REM_RE = Regex("""\ba las?\s+\d|\ben\s+\d+\s*(min|minutos|hora|horas|h)\b|\b\d{1,2}:\d{2}\b|\b\d{1,2}\s?(am|pm)\b""", RegexOption.IGNORE_CASE)

    fun looksTimed(text: String) = REM_RE.containsMatchIn(text)

    private val IN_RE = Regex("""\ben\s+(\d{1,3})\s*(min|minuto|minutos|h|hora|horas)\b""")
    private val CLOCK_RE = Regex("""\b(\d{1,2}):(\d{2})\b""")
    private val AMPM_RE = Regex("""\b(\d{1,2})\s?(am|pm|a\.\s?m\.|p\.\s?m\.)""")
    private val ALAS_RE = Regex("""\ba las?\s+(\d{1,2})\b""")
    private val PM_RE = Regex("""de la (tarde|noche)|\bpm\b|p\.\s?m\.""")
    private val AM_RE = Regex("""de la (mañana|madrugada)|\bam\b|a\.\s?m\.""")
    private val TOMORROW_RE = Regex("""(?<!de la )(?<!pasado )\bmañana\b""")

    /**
     * La hora escrita en el texto, ya como (día, «HH:MM»), para ofrecerla elegida al crear: «en 10 min», «en 2 horas»,
     * «18:30», «5 pm», «a las 5 de la tarde», «mañana a las 9». Sin «am/pm» ni «de la tarde», una hora de 1 a 11 se toma
     * en la próxima vez que llegue (a las 3 de la tarde, «a las 7» es hoy 19:00). Si la hora ya pasó hoy, es mañana.
     * Sin hora clara: null (la persona elige entre las opciones de siempre).
     */
    fun timeIn(text: String, today: String, nowMin: Int): Pair<String, String>? {
        val t = text.lowercase(Locale.ROOT)
        IN_RE.find(t)?.let { m ->
            val n = m.groupValues[1].toInt()
            val plus = if (m.groupValues[2].startsWith("m")) n else n * 60
            if (plus <= 0 || plus > 48 * 60) return null
            val total = nowMin + plus
            return add(today, total / 1440) to hm(total % 1440)
        }
        val pm = PM_RE.containsMatchIn(t)
        val am = AM_RE.containsMatchIn(t)
        var h: Int; var m = 0
        val clock = CLOCK_RE.find(t); val ampm = AMPM_RE.find(t); val alas = ALAS_RE.find(t)
        when {
            clock != null -> { h = clock.groupValues[1].toInt(); m = clock.groupValues[2].toInt() }
            ampm != null -> h = ampm.groupValues[1].toInt()
            alas != null -> h = alas.groupValues[1].toInt()
            else -> return null
        }
        if (h > 23 || m > 59) return null
        when {
            pm && h in 1..11 -> h += 12
            am && h == 12 -> h = 0
            !pm && !am && h in 1..11 && clock?.groupValues?.get(1)?.length != 2 -> {
                // sin marca: la próxima vez que llegue esa hora (mañana o tarde)
                val morning = h * 60 + m; val evening = (h + 12) * 60 + m
                h = if (morning > nowMin || evening <= nowMin) h else h + 12
            }
        }
        val at = h * 60 + m
        val day = when {
            t.contains("pasado mañana") -> add(today, 2)
            TOMORROW_RE.containsMatchIn(t) -> add(today, 1)
            at > nowMin -> today
            else -> add(today, 1)
        }
        return day to hm(at)
    }

    // ---------------------------------------------------------------- horas y fechas

    fun mins(t: String): Int = (t.substring(0, 2).toIntOrNull() ?: 0) * 60 + (t.substring(3, 5).toIntOrNull() ?: 0)
    fun hm(n: Int): String { val c = n.coerceIn(0, 1439); return "%02d:%02d".format(c / 60, c % 60) }
    fun sortKey(i: Item) = "${i.day ?: "9999-99-99"}T${i.time ?: "23:59"}"

    private val ES = Locale("es", "MX")
    private val DN = listOf("domingo", "lunes", "martes", "miércoles", "jueves", "viernes", "sábado")
    private val DS = listOf("dom", "lun", "mar", "mié", "jue", "vie", "sáb")
    private val MN = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")

    fun date(s: String): LocalDate = LocalDate.parse(s)
    fun add(s: String, days: Int) = date(s).plusDays(days.toLong()).toString()
    fun addMonths(s: String, n: Int): String = date(s).plusMonths(n.toLong()).toString()   // el 31 cae en el último día del mes
    fun mondayOf(s: String) = date(s).let { it.minusDays((it.dayOfWeek.value - 1).toLong()) }.toString()
    private fun dow(s: String) = date(s).dayOfWeek.value % 7   // domingo = 0, como en el prototipo
    fun cap(t: String) = t.replaceFirstChar { it.uppercase(ES) }
    fun monthName(month: Int) = MN[month - 1]
    fun longDate(s: String) = date(s).let { "${cap(DN[dow(s)])} ${it.dayOfMonth} de ${MN[it.monthValue - 1]}" }
    fun shortDate(s: String) = date(s).let { "${DS[dow(s)]} ${it.dayOfMonth} ${MN[it.monthValue - 1].take(3)}" }
    fun dayLabel(d: String, today: String) = when (d) {
        today -> "Hoy"; add(today, 1) -> "Mañana"; add(today, -1) -> "Ayer"; else -> shortDate(d)
    }
    fun monthTitle(s: String) = date(s).let { "${cap(it.month.getDisplayName(TextStyle.FULL, ES))} ${it.year}" }
    fun weekTitle(s: String): String {
        val a = date(mondayOf(s)); val b = a.plusDays(6)
        return "${a.dayOfMonth} ${MN[a.monthValue - 1].take(3)} – ${b.dayOfMonth} ${MN[b.monthValue - 1].take(3)}"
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

    /** «13:00 – 14:00», «Sin hora» o «Sin fecha». */
    fun range(i: Item) = when {
        i.day == null -> "Sin fecha"
        i.time == null -> "Sin hora"
        else -> "${i.time} – ${hm(minOf(mins(i.time) + i.minutes, 1439))}"
    }

    /** «en 45 min», «en 2 h 10 min», «en 3 días». */
    fun countdown(i: Item, today: String, nowMin: Int): String {
        val days = (date(i.day ?: today).toEpochDay() - date(today).toEpochDay()).toInt()
        val diff = days * 1440 + mins(i.time ?: "00:00") - nowMin
        return when {
            diff < 60 -> "${diff.coerceAtLeast(0)} min"
            diff < 1440 -> "${diff / 60} h" + if (diff % 60 != 0) " ${diff % 60} min" else ""
            else -> (diff / 1440).let { "$it ${if (it == 1) "día" else "días"}" }
        }
    }

    // ---------------------------------------------------------------- reglas

    /** Vencido: recordatorio sin hacer cuya fecha y hora ya pasaron (o el hub ya lo marcó así). */
    fun isOver(i: Item, nowKey: String) = i.isReminder && !i.done && i.day != null && (i.late || sortKey(i) < nowKey)
    fun lookOf(i: Item, nowKey: String) = when { isOver(i, nowKey) -> Tone.OVERDUE; i.isReminder -> Tone.REMINDER; i.isEvent -> Tone.EVENT; else -> Tone.TASK }

    fun doing(items: List<Item>) = items.count { it.isTask && it.status == Item.Status.DOING }
    fun topList(items: List<Item>, today: String) =
        items.filter { it.isTask && it.top && (it.status != Item.Status.DONE || (it.doneAt ?: "").startsWith(today)) }

    /** null si se puede; si no, el aviso para el usuario (la misma regla que aplica el hub). */
    fun canStart(items: List<Item>, i: Item): String? =
        if (i.status != Item.Status.DOING && doing(items) >= WIP) "Ya tienes $WIP en curso. Termina uno antes de empezar otro." else null

    fun canTop(items: List<Item>, i: Item, today: String): String? =
        if (!i.top && topList(items, today).size >= TOP) "Ya tienes $TOP. Quita una para elegir otra." else null

    // ---------------------------------------------------------------- calendario

    fun itemsOn(items: List<Item>, d: String) = items.filter { it.day == d }.sortedBy { if (it.time == null) -1 else mins(it.time) }

    /**
     * Rango de la línea del día: una hora antes del primero a una después del último, al menos 9 horas; si es hoy, incluye
     * la hora actual. Así cabe en una pantalla sin desplazarse.
     */
    fun dayRange(items: List<Item>, isToday: Boolean, nowMin: Int): Pair<Int, Int> {
        val timed = items.filter { it.time != null }
        var s = timed.minOfOrNull { mins(it.time!!) } ?: (8 * 60)
        var e = timed.maxOfOrNull { mins(it.time!!) + maxOf(it.minutes, 30) } ?: (18 * 60)
        if (isToday) { s = minOf(s, nowMin); e = maxOf(e, nowMin) }
        s = maxOf(0, Math.floorDiv(s - 60, 60) * 60)
        e = minOf(1440, Math.floorDiv(e + 60 + 59, 60) * 60)
        if (e - s < MIN_SPAN) { s = maxOf(0, minOf(s, 1440 - MIN_SPAN)); e = s + MIN_SPAN }
        return s to e
    }

    data class Placed(val item: Item, val lane: Int, val lanes: Int)

    /** Reparte en carriles lo que se traslapa (cada grupo que se encima comparte el número de carriles). */
    fun layout(list: List<Item>): List<Placed> {
        val out = mutableListOf<Placed>()
        val cluster = mutableListOf<Pair<Item, Int>>()
        val lanes = mutableListOf<Int>()
        var end = 0
        fun flush() { cluster.forEach { out.add(Placed(it.first, it.second, lanes.size)) }; cluster.clear(); lanes.clear() }
        list.filter { it.time != null }.sortedBy { mins(it.time!!) }.forEach { it ->
            val s = mins(it.time!!); val e = s + maxOf(it.minutes, 30)
            if (cluster.isNotEmpty() && s >= end) flush()
            var lane = lanes.indexOfFirst { x -> x <= s }
            if (lane < 0) { lane = lanes.size; lanes.add(0) }
            lanes[lane] = e
            end = if (cluster.isEmpty()) e else maxOf(end, e)
            cluster.add(it to lane)
        }
        flush()
        return out
    }

    /** Minuto donde cae un punto de la línea de tiempo, ajustado a 15 min y sin salirse del rango. */
    fun snap(fraction: Float, s: Int, e: Int): Int {
        val m = Math.round((s + fraction.coerceIn(0f, 1f) * (e - s)) / SNAP.toFloat()) * SNAP
        return m.coerceIn(s, maxOf(s, e - 30))
    }

    // ---------------------------------------------------------------- recordatorios

    data class ReminderView(val next: Item?, val over: List<Item>, val today: List<Item>, val tomorrow: List<Item>,
                            val week: List<Item>, val later: List<Item>, val open: Int)

    fun reminderView(items: List<Item>, today: String, nowKey: String): ReminderView {
        val rs = items.filter { it.isReminder && it.occurrence == 0 }
        val over = rs.filter { isOver(it, nowKey) }.sortedBy(::sortKey)
        val rest = rs.filter { !isOver(it, nowKey) }.sortedBy(::sortKey)
        val tm = add(today, 1); val wk = add(today, 7)
        return ReminderView(
            next = rest.firstOrNull { !it.done && sortKey(it) >= nowKey },
            over = over,
            today = rest.filter { it.day == today },
            tomorrow = rest.filter { it.day == tm },
            week = rest.filter { (it.day ?: "") > tm && (it.day ?: "") <= wk },
            later = rest.filter { (it.day ?: "") > wk },
            open = rest.count { !it.done } + over.size,
        )
    }

    // ---------------------------------------------------------------- pendientes

    // 0.27: las compras tienen su propia pestaña; en Pendientes ya no hay filtro «Compras» ni aparecen
    enum class Filter(val label: String) { ALL("Todos"), TODAY("Hoy"), NEXT("Próximos"), NONE("Sin fecha") }

    data class TaskView(val tops: List<Item>, val late: List<Item>, val today: List<Item>, val next: List<Item>, val noDate: List<Item>,
                        val done: List<Item>, val todayTotal: Int, val todayDone: Int, val counts: Map<Filter, Int>)

    /** Pendientes de verdad: lo que no es de la lista de compras. */
    fun chores(items: List<Item>) = items.filter { it.isTask && !it.isShopping }

    fun taskView(items: List<Item>, today: String): TaskView {
        val ts = chores(items)
        val open = ts.filter { it.status != Item.Status.DONE }
        val done = ts.filter { it.status == Item.Status.DONE }.sortedByDescending { it.doneAt ?: "" }
        val tops = topList(ts, today)
        val topIds = tops.map { it.id }.toSet()
        val rest = open.filter { it.id !in topIds }
        val dated = { i: Item -> i.day != null }
        val forToday = ts.filter { it.day == today }
        return TaskView(
            tops = tops,
            late = rest.filter { dated(it) && it.day!! < today }.sortedBy(::sortKey),
            today = rest.filter { it.day == today }.sortedBy(::sortKey),
            next = rest.filter { dated(it) && it.day!! > today }.sortedBy(::sortKey),
            noDate = rest.filter { !dated(it) },
            done = done,
            todayTotal = forToday.size,
            todayDone = forToday.count { it.status == Item.Status.DONE },
            counts = mapOf(Filter.ALL to open.size, Filter.TODAY to open.count { it.day == today },
                           Filter.NEXT to open.count { dated(it) && it.day!! > today }, Filter.NONE to open.count { !dated(it) }),
        )
    }

    fun column(items: List<Item>, status: Item.Status): List<Item> {
        val l = chores(items).filter { it.status == status }
        return if (status == Item.Status.DONE) l.sortedByDescending { it.doneAt ?: "" } else l.sortedBy { it.day ?: "9" }
    }

    // ---------------------------------------------------------------- notas

    fun notesView(notes: List<Note>, query: String): Pair<List<Note>, List<Note>> {
        val q = query.trim().lowercase()
        // 0.26: en el orden que manda el hub (el que eligió la persona al mover notas; sin mover, la más nueva arriba)
        val l = notes.filter { q.isEmpty() || it.text.lowercase().contains(q) }
        return l.filter { it.pin } to l.filter { !it.pin }
    }

    /** El color suave de cada nota sale de su id (no se guarda). 0 lila, 1 menta, 2 durazno, 3 rosa. */
    fun noteColor(id: Int) = Math.floorMod(id, 4)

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
