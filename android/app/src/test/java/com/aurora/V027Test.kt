package com.aurora

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.27: Compras en su propia pestaña (pasillos, carrito, tiendas, lo de siempre, compartir) y Hoy con saludo y mosaicos. */
class V027Test {
    private val today = "2026-12-22"
    private fun buy(id: Int, title: String, aisle: String = "", qty: String = "", store: String = "", done: Boolean = false, doneAt: String? = null) =
        Item(id, Item.Kind.TASK, title, list = "compras", qty = qty, aisle = aisle, store = store,
             status = if (done) Item.Status.DONE else Item.Status.TODO, doneAt = doneAt)

    private val state = AgendaState(listOf(
        buy(1, "tortilla", "Panadería y tortillería", "2 kg", "Soriana"),
        buy(2, "jitomate", "Frutas y verduras", store = "Soriana"),
        buy(3, "garrafones", "Bebidas", "3"),
        buy(4, "café", "Despensa", done = true, doneAt = "2026-12-22T09:00:00"),
        buy(5, "foco raro", ""),   // apuntado sin conexión: aún sin pasillo
        Item(6, Item.Kind.TASK, "llamar al técnico", today, top = true),
        Item(7, Item.Kind.TASK, "reporte", top = true, status = Item.Status.DONE, doneAt = "2026-12-22T08:00:00"),
    ), loaded = true)

    // ---- la pestaña Compras

    @Test fun shoppingGoesByAisleInStoreOrderWithTheCartApart() {
        val v = Shopping.view(state.items, null)
        assertEquals(listOf("Frutas y verduras", "Panadería y tortillería", "Bebidas", "Otros"), v.groups.map { it.first })
        assertEquals(listOf(4), v.bought.map { it.id })
        assertEquals(4, v.open); assertEquals(1, v.inCart)
        assertEquals(listOf("Soriana"), v.stores)
        val soriana = Shopping.view(state.items, "soriana")
        assertEquals(setOf(1, 2), soriana.groups.flatMap { it.second }.map { it.id }.toSet())
    }

    @Test fun purchasesAreNotChoresAnymore() {
        val v = Agenda.taskView(state.items, today)
        assertTrue((v.tops + v.late + v.today + v.next + v.noDate + v.done).none { it.isShopping })
        assertTrue(Agenda.column(state.items, Item.Status.TODO).none { it.isShopping })
        assertEquals(1, v.counts[Agenda.Filter.ALL])
    }

    @Test fun linesReadLikeAPerson() {
        assertEquals("2 kg de tortilla", Shopping.line(state.items[0]))
        assertEquals("3 garrafones", Shopping.line(state.items[2]))
        assertEquals("jitomate", Shopping.line(state.items[1]))
        assertEquals("2 kg · Soriana", Shopping.detail(state.items[0]))
        assertEquals("", Shopping.detail(state.items[4]))
    }

    @Test fun shareTextIsByAisleAndCanBeForOneStore() {
        val all = Shopping.share(state.items, null)
        assertTrue(all.startsWith("Lista de compras\n\nFrutas y verduras\n- jitomate"))
        assertTrue(all.contains("- 2 kg de tortilla") && all.contains("- 3 garrafones") && !all.contains("café"))
        val soriana = Shopping.share(state.items, "Soriana")
        assertTrue(soriana.startsWith("Lista de compras para Soriana") && !soriana.contains("garrafones"))
        assertEquals("", Shopping.share(emptyList(), null))
    }

    @Test fun usualOnesOnlySuggestWhatIsNotInTheList() {
        val s = Shopping.suggestions("""{"items":[{"text":"café","qty":"","aisle":"Despensa","tienda":"","times":3},
            {"text":"Jitomate","times":2},{"text":"","times":5}]}""")
        assertEquals(listOf("café", "Jitomate"), s.map { it.text })
        assertEquals(listOf("café"), Shopping.fresh(s, state.items).map { it.text })   // el café ya se compró; el jitomate falta
        assertTrue(Shopping.suggestions("no es json").isEmpty())
    }

    @Test fun twinsAreFoundWithoutAccentsOrCase() {
        assertNotNull(Shopping.twin(state.items, "JITOMATE"))
        assertNotNull(Shopping.twin(state.items, "2 kg de tortilla"))
        assertNull(Shopping.twin(state.items, "café"))   // ya está en el carrito: se puede volver a apuntar
    }

    @Test fun aShopChangeIsShownAtOnceSentByItsRouteAndUndoable() {
        val c = Change("shop", "task", 1, mapOf("aisle" to "Despensa"))
        val after = AgendaEdit.apply(state, c, "2026-12-22T10:00:00")
        assertEquals("Despensa", after.find(Item.Kind.TASK, 1)!!.aisle)
        assertEquals("2 kg", after.find(Item.Kind.TASK, 1)!!.qty)   // lo que no viene se queda
        val (method, path, body) = AgendaEdit.request(c)
        assertEquals("POST", method); assertEquals("/tasks/1/shop", path)
        assertEquals("Despensa", JSONObject(body!!).getString("aisle")); assertFalse(JSONObject(body).has("qty"))
        assertEquals(listOf(Change("shop", "task", 1, mapOf("aisle" to "Panadería y tortillería"))), AgendaEdit.inverse(state, c))
    }

    @Test fun addingAPurchaseKeepsQuantityAisleAndStore() {
        val c = Change("add", "task", -9, mapOf("text" to "pan", "list" to "compras", "tienda" to "Oxxo"))
        val i = AgendaEdit.apply(state, c, "2026-12-22T10:00:00").find(Item.Kind.TASK, -9)!!
        assertTrue(i.isShopping); assertEquals("Oxxo", i.store); assertEquals("Otros", Shopping.aisleOf(i))
        assertEquals("Oxxo", JSONObject(AgendaEdit.request(c).third!!).getString("tienda"))
    }

    @Test fun thePhoneCopyAndTheHubKeepTheNewFields() {
        val back = Agenda.read(Agenda.write(state))!!.find(Item.Kind.TASK, 1)!!
        assertEquals(Triple("2 kg", "Panadería y tortillería", "Soriana"), Triple(back.qty, back.aisle, back.store))
        val hub = Agenda.parse("""{"tasks":{"todo":[{"id":3,"text":"leche","list":"compras","qty":"2 litros","aisle":"Lácteos y huevo","tienda":"Oxxo"}]}}""", null)
            .find(Item.Kind.TASK, 3)!!
        assertEquals(Triple("2 litros", "Lácteos y huevo", "Oxxo"), Triple(hub.qty, hub.aisle, hub.store))
        val old = Agenda.parse("""{"tasks":{"todo":[{"id":3,"text":"leche","list":"compras"}]}}""", null).find(Item.Kind.TASK, 3)!!
        assertEquals("", old.qty); assertEquals("Otros", Shopping.aisleOf(old))   // un hub viejo no manda pasillo
    }

    @Test fun aislesMatchTheHub() {
        // el mismo orden que hub/aurora/compras.py (PASILLOS)
        assertEquals(12, Shopping.AISLES.size); assertEquals("Frutas y verduras", Shopping.AISLES.first()); assertEquals("Otros", Shopping.AISLES.last())
    }

    // ---- Hoy

    @Test fun todayTilesComeFromTheSameAgenda() {
        val t = TodayCards.tiles(state, today)
        assertEquals(4, t.shopping)
        assertEquals(listOf("jitomate", "tortilla", "garrafones"), t.shoppingNames)
        assertEquals(1, t.tops); assertEquals(listOf("llamar al técnico"), t.topNames)
    }

    @Test fun todayHeaderGreetsAndCounts() {
        assertEquals("Buenas tardes" to "Martes 22 de diciembre", TodayCards.header(15, today, 3, 8, online = true))   // el anillo dice 3/8
        assertEquals("Martes 22 de diciembre · todo listo", TodayCards.header(9, today, 8, 8, online = true).second)
        assertEquals("Martes 22 de diciembre", TodayCards.header(9, today, 0, 0, online = true).second)
        assertTrue(TodayCards.header(22, today, 1, 2, online = false).second.contains("sin conexión"))
        assertEquals("Buenas noches", TodayCards.header(22, today, 1, 2, online = true).first)
    }

    @Test fun moneyTileShowsTheAmountAlone() {
        val snap = """{"totals":{"available":3258.0},"accounts":[{"name":"Efectivo","balance":2160.0}]}"""
        assertEquals("$3,258.00" to "Efectivo $2,160.00", TodayCards.moneyTile(snap))
        assertNull(TodayCards.moneyTile(null))
    }
}
