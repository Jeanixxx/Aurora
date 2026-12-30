package com.aurora

import org.json.JSONArray
import org.json.JSONObject

/**
 * 0.32: la agenda en la forma que dibuja la interfaz (assets/interfaz/datos.js) y los cambios que ella pide, de vuelta al
 * vocabulario de [Change]. Lógica pura, sin Android: se prueba en la JVM.
 */
object Interfaz {
    private val OPS = setOf("add", "reschedule", "schedule", "complete", "reopen", "status", "top", "shop", "delete", "pin", "move", "to_task")
    private val KINDS = setOf(Change.REMINDER, Change.TASK, Change.NOTE)

    fun item(i: Item): JSONObject = JSONObject().put("id", i.key).put("n", i.id).put("k", if (i.isTask) "task" else "rem").put("t", i.title).apply {
        i.day?.let { put("day", it) }
        i.time?.let { put("time", it) }
        if (i.dur > 0) put("dur", i.dur)
        if (i.isDone) put("done", true)
        if (i.status == Item.Status.DOING) put("doing", true)
        if (i.top) put("top", true)
        if (i.note.isNotBlank()) put("note", i.note)
        Agenda.repeatLabel(i.repeat)?.let { put("rep", it) }
        if (i.occurrence > 0) put("occ", i.occurrence)
        if (i.late) put("late", true)
        if (i.suggested) put("suggested", true)   // 0.35: fecha propuesta por Aurora
        i.step?.let { put("step", it.json()) }     // 0.35: el botón listo; al tocarlo la pantalla llama a N.paso
    }

    /** Una compra. «o»: el lugar de su pasillo en la tienda, para ordenar la lista. */
    private fun compra(i: Item) = JSONObject().put("id", i.key).put("n", i.id).put("t", Agenda.cap(i.title)).put("q", i.qty)
        .put("a", Shopping.aisleOf(i)).put("s", i.store).put("o", Shopping.AISLES.indexOf(Shopping.aisleOf(i))).apply { if (i.isDone) put("done", true) }

    private fun lado(s: DupSide) = JSONObject().put("id", (if (s.kind == "reminder") "r" else "t") + s.id).put("t", s.text).put("d", s.said)

    fun agenda(s: AgendaState, pares: List<DupPair>, siempre: List<Suggestion>, enLinea: Boolean, enFila: Int, hoy: String): JSONObject {
        fun <T> lista(l: List<T>, f: (T) -> JSONObject) = JSONArray().also { a -> l.forEach { a.put(f(it)) } }
        return JSONObject()
            .put("items", lista(s.items.filter { !it.isShopping && !it.isEvent }, ::item))
            .put("shop", lista(Shopping.items(s.items), ::compra))
            .put("usual", lista(Shopping.fresh(siempre, s.items).take(8)) { JSONObject().put("t", Agenda.cap(it.text)).put("x", it.text).put("q", it.qty).put("a", it.aisle).put("s", it.store) })
            .put("notes", lista(s.notes) { JSONObject().put("id", it.key).put("n", it.id).put("t", it.text).put("pin", it.pin).put("w", Agenda.noteDate(it.createdAt, hoy)) })
            .put("pairs", lista(pares) { JSONObject().put("key", it.key).put("a", lado(it.a)).put("b", lado(it.b)) })
            .put("online", enLinea).put("queued", enFila).put("loaded", s.loaded)
    }

    /** Las citas del teléfono de un mes: solo se ven. */
    fun citas(mes: String, l: List<AgendaEvent>): JSONArray = JSONArray().also { a ->
        l.forEachIndexed { n, e ->
            a.put(JSONObject().put("id", "e$mes-$n").put("k", "ev").put("t", e.title).put("day", e.day).put("note", e.where).apply {
                e.time?.let { put("time", it); put("dur", e.minutes) }
            })
        }
    }

    /**
     * Los cambios que pide la pantalla. Lo nuevo llega con id 0: [provisional] le da su número, y los cambios que vienen detrás
     * con id 0 hablan de eso mismo. Lo que no esté en el vocabulario se rechaza.
     */
    fun cambios(texto: String, provisional: () -> Int): List<Change> {
        val a = JSONArray(texto)
        var nuevo = 0
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val op = o.getString("op"); val kind = o.getString("kind")
            require(op in OPS && kind in KINDS) { "no conozco «$op» de «$kind»" }
            val data = LinkedHashMap<String, Any?>()
            o.optJSONObject("data")?.let { d -> d.keys().forEach { k -> data[k] = if (d.isNull(k)) null else d.get(k) } }
            if (op == "add") nuevo = provisional()
            if (op == "to_task") data["tmp"] = provisional()
            Change(op, kind, o.getInt("id").let { if (it == 0) nuevo else it }, data)
        }
    }

    /**
     * ¿Se pueden hacer, uno tras otro? null si sí; si no, por qué. Son las reglas de siempre ([AgendaEdit.problem]) y la madrugada,
     * que la pantalla pregunta antes de llegar aquí.
     */
    fun problema(s: AgendaState, cambios: List<Change>, hoy: String, ahora: String): String? {
        var estado = s
        for (c in cambios) {
            AgendaEdit.problem(estado, c, hoy)?.let { return it }
            AgendaEdit.needsEarlyConfirm(estado, c)?.let { return "A las $it es de madrugada. Confírmelo antes." }
            estado = AgendaEdit.apply(estado, c, ahora)
        }
        return null
    }

    /** Algo abierto que parece lo mismo que lo que se va a crear (la misma regla que usa Aurora por voz). */
    fun gemelo(s: AgendaState, texto: String): Item? =
        s.items.firstOrNull { (it.isReminder || it.isTask) && !it.isShopping && !it.isDone && it.occurrence == 0 && Similar.same(it.title, texto) }

    /** «$3,258» o «$3,258.15»: los centavos solo si hay. */
    fun dinero(v: String) = v.removeSuffix(".00")

    /** Las tarjetas de lo anotado en un turno, con la operación que las hizo («added» ofrece «Deshacer»). */
    fun recibo(ops: List<UiOp>, s: AgendaState, hoy: String): JSONArray = JSONArray().also { a ->
        Receipt.lines(ops, s, hoy).forEach { l ->
            a.put(JSONObject().put("key", l.key).put("verb", l.verb).put("kind", l.kind).put("title", l.title).put("when", l.whenText.orEmpty())
                .put("op", ops.last { it.key == l.key }.op))
        }
    }
}
