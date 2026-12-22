package com.aurora

import org.json.JSONObject
import java.text.Normalizer

/** 0.27: algo que compras seguido (del hub, /compras/sugerencias). Solo se sugiere: nada se agrega solo. */
data class Suggestion(val text: String, val qty: String, val aisle: String, val store: String, val times: Int)

/**
 * La lista de compras (0.27): lógica pura de la pestaña Compras. Una compra es un pendiente con list = «compras»; el hub le
 * pone cantidad y pasillo al apuntarla (hub/aurora/compras.py). Sin Android: se prueba en la JVM.
 */
object Shopping {
    /** El orden en que se recorre una tienda: el mismo que hub/aurora/compras.py (PASILLOS). */
    val AISLES = listOf("Frutas y verduras", "Carnes y pescados", "Lácteos y huevo", "Panadería y tortillería", "Despensa", "Bebidas",
                        "Congelados", "Limpieza", "Higiene y farmacia", "Mascotas", "Hogar y ferretería", "Otros")
    const val OTHER = "Otros"

    /** [groups]: lo que falta, por pasillo y en el orden de la tienda. [bought]: lo ya tachado, lo más reciente arriba. */
    data class View(val groups: List<Pair<String, List<Item>>>, val bought: List<Item>, val stores: List<String>, val open: Int, val inCart: Int)

    fun items(all: List<Item>) = all.filter { it.isTask && it.isShopping && it.occurrence == 0 }

    fun aisleOf(i: Item) = i.aisle.takeIf { it in AISLES } ?: OTHER

    /** [store]: solo lo de esa tienda (null = todas). Las tiendas que se ofrecen salen de lo que falta comprar. */
    fun view(all: List<Item>, store: String?): View {
        val mine = items(all)
        val open = mine.filter { it.status != Item.Status.DONE }
        val stores = open.map { it.store }.filter { it.isNotBlank() }.distinctBy(::fold).sortedBy(::fold)
        val shown = if (store == null) open else open.filter { fold(it.store) == fold(store) }
        val byAisle = shown.groupBy(::aisleOf)
        val bought = mine.filter { it.status == Item.Status.DONE }.sortedByDescending { it.doneAt ?: "" }
        return View(AISLES.mapNotNull { a -> byAisle[a]?.sortedBy { fold(it.title) }?.let { a to it } }, bought, stores, shown.size, bought.size)
    }

    /** «2 kg de tortilla», «3 garrafones», «escoba». */
    fun line(i: Item): String {
        val q = i.qty.trim()
        return when {
            q.isEmpty() -> i.title
            q.all { it.isDigit() } -> "$q ${i.title}"
            else -> "$q de ${i.title}"
        }
    }

    /** Lo que se ve bajo el nombre en la fila: cantidad y tienda. */
    fun detail(i: Item) = listOf(i.qty.trim(), i.store.trim()).filter { it.isNotEmpty() }.joinToString(" · ")

    /** El texto para mandar por WhatsApp o donde sea: por pasillo, como el del hub. Vacío si no hay nada. */
    fun share(all: List<Item>, store: String?): String {
        val v = view(all, store)
        if (v.groups.isEmpty()) return ""
        val out = StringBuilder("Lista de compras" + (store?.let { " para $it" } ?: ""))
        v.groups.forEach { (aisle, l) ->
            out.append("\n\n").append(aisle)
            l.forEach { out.append("\n- ").append(line(it)) }
        }
        return out.toString()
    }

    fun suggestions(body: String?): List<Suggestion> {
        val a = body?.let { runCatching { JSONObject(it).optJSONArray("items") }.getOrNull() } ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("text").isNotBlank() }.map {
            Suggestion(it.optString("text"), it.optString("qty"), it.optString("aisle"), it.optString("tienda"), it.optInt("times"))
        }
    }

    /** Las sugerencias que no están ya en la lista (pudiste agregarlas desde que llegaron). */
    fun fresh(s: List<Suggestion>, all: List<Item>): List<Suggestion> {
        val open = items(all).filter { it.status != Item.Status.DONE }.map { fold(it.title) }.toSet()
        return s.filter { fold(it.text) !in open }
    }

    /** ¿Ya está en la lista algo que se llama igual? (sin acentos ni mayúsculas) */
    fun twin(all: List<Item>, text: String): Item? {
        val k = fold(text)
        return items(all).firstOrNull { it.status != Item.Status.DONE && (fold(it.title) == k || fold(line(it)) == k) }
    }

    fun fold(s: String): String = Normalizer.normalize(s.lowercase().trim(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        .replace(Regex("\\s+"), " ")
}
