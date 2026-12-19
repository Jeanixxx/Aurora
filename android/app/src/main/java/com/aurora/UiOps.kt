package com.aurora

import org.json.JSONObject

/**
 * Lo que el hub dice que cambió en el turno (ui.ops) y qué vista abrir (ui.view). Todo con valores cerrados: lo que no
 * esté en la lista se ignora, nunca se pinta ni se ejecuta texto del modelo. Se anima por tipo e id y los datos se
 * vuelven a leer del hub. Sin Android: se prueba en la JVM.
 */
data class UiOp(val op: String, val kind: String, val id: Int, val to: String? = null, val day: String? = null) {
    /** La llave de la cosa en la pantalla (igual que Item.key / Note.key). */
    val key get() = when (kind) { "reminder" -> "r$id"; "task" -> "t$id"; else -> "n$id" }
}

data class UiView(val calendar: String? = null, val date: String? = null, val tasks: String? = null, val filter: String? = null)

data class UiCommand(val view: UiView?, val ops: List<UiOp>) {
    companion object {
        private val OPS = setOf("added", "changed", "done", "reopened", "moved", "deleted", "topped")
        private val KINDS = setOf("reminder", "task", "note")
        private val COLUMNS = setOf("todo", "doing", "done")
        private val DAY = Regex("""^\d{4}-\d{2}-\d{2}$""")
        const val MAX_ANIMATED = 3   // con muchos cambios se animan los 3 primeros y el resto solo se refresca

        fun parse(reply: JSONObject?): UiCommand? {
            val ui = reply?.optJSONObject("ui") ?: return null
            val v = ui.optJSONObject("view")
            fun pick(o: JSONObject, k: String, allowed: Set<String>) = o.optString(k).takeIf { it in allowed }
            val view = v?.let {
                UiView(pick(it, "calendar", setOf("day", "week", "month")), it.optString("date").takeIf { d -> DAY.matches(d) },
                       pick(it, "tasks", setOf("list", "board")), pick(it, "filter", setOf("all", "today", "next", "none")))
            }?.takeIf { it != UiView() }
            val a = ui.optJSONArray("ops")
            val ops = (0 until (a?.length() ?: 0)).mapNotNull { i ->
                val o = a!!.optJSONObject(i) ?: return@mapNotNull null
                val op = o.optString("op"); val kind = o.optString("kind")
                val id = o.optInt("id", -1)
                if (op !in OPS || kind !in KINDS || id < 0 || !o.has("id")) null
                else UiOp(op, kind, id, o.optString("to").takeIf { it in COLUMNS }, o.optString("day").takeIf { d -> DAY.matches(d) })
            }
            return if (view == null && ops.isEmpty()) null else UiCommand(view, ops)
        }
    }
}
