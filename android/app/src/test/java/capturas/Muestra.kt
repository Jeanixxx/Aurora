package capturas

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Datos de muestra con la forma exacta del hub (hub/aurora/api.py: /board, /notes, /today, /learned…), con fechas
 * alrededor de hoy para que el calendario, «Hoy» y los vencidos se vean como en un día normal. Inventados: nada viene
 * del hub ni del teléfono de Jean.
 */
object Muestra {
    private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
    // 0.29: en el emulador, la hora la fija el flujo de GitHub (-PcapturasAhora, la misma que pone reloj.sh en el emulador);
    // así lo vencido y lo hecho salen igual en cada corrida
    private val fixed: LocalDateTime? = System.getProperty("capturas.ahora")?.takeIf { it.isNotBlank() }?.let { LocalDateTime.parse(it) }
    private val now get() = (fixed ?: LocalDateTime.now()).withNano(0)
    private val today get() = now.toLocalDate()

    private fun at(days: Long, time: String) = LocalDateTime.of(today.plusDays(days), LocalTime.parse(time))
    private fun iso(t: LocalDateTime) = t.format(ISO)
    private fun day(days: Long) = today.plusDays(days).toString()
    private val stamp get() = iso(now.minusHours(2))

    private class Rem(val id: Int, val text: String, val days: Long, val time: String, val dur: Int? = null,
                      val note: String = "", val repeat: String? = null)

    // Recordatorios: hoy (los que ya pasaron salen hechos, salvo uno que queda vencido), los próximos días y uno semanal.
    private val reminders = listOf(
        Rem(1, "Revisar el compresor de la línea 2", 0, "08:30", 30),
        Rem(2, "Junta de mantenimiento", 0, "12:30", 60, "Sala B. Llevar el reporte de paros."),
        Rem(3, "Pagar la luz", 0, "17:00"),
        Rem(4, "Llamar a mamá", 0, "20:30", repeat = "weekly"),
        Rem(5, "Cambiar el filtro del agua", 1, "09:00"),
        Rem(6, "Cita en el taller", 2, "11:00", 90, "Afinación y revisar frenos"),
        Rem(7, "Regar las plantas", 0, "07:30", repeat = "daily"),
        Rem(8, "Cumpleaños de Ana", 5, "10:00"),
        Rem(9, "Renovar el seguro del coche", 12, "10:00"),
    )

    private fun remJson(r: Rem, due: LocalDateTime) = JSONObject().put("id", r.id).put("due", iso(due)).put("text", r.text)
        .put("repeat", r.repeat ?: JSONObject.NULL).put("dur", r.dur ?: JSONObject.NULL).put("note", r.note).put("updated_at", stamp)

    fun board(): String {
        val overdue = JSONArray()
        val upcoming = mutableListOf<Pair<LocalDateTime, JSONObject>>()
        val done = JSONArray()
        // vencido sin hacer: ayer en la tarde
        overdue.put(JSONObject().put("id", 20).put("due", iso(at(-1, "18:00"))).put("text", "Enviar el reporte semanal")
            .put("repeat", JSONObject.NULL).put("dur", JSONObject.NULL).put("note", "").put("updated_at", stamp))
        for (r in reminders) {
            var due = at(r.days, r.time)
            if (due <= now) {
                if (r.repeat == null) {   // ya pasó hoy: lo marcaste hecho
                    done.put(remJson(r, due).put("done_at", iso(due.plusMinutes(5))).put("done", true))
                    continue
                }
                due = if (r.repeat == "daily") due.plusDays(1) else due.plusDays(7)
            }
            val step = when (r.repeat) { "daily" -> 1L; "weekly" -> 7L; else -> 0L }
            var d = due
            while (d <= now.plusDays(120)) {
                upcoming.add(d to remJson(r, d))
                if (step == 0L) break
                d = d.plusDays(step)
            }
        }
        val rs = JSONArray().also { a -> upcoming.sortedBy { it.first }.take(300).forEach { a.put(it.second) } }
        val tasks = JSONObject()
            .put("todo", JSONArray()
                .put(task(31, "Revisar la tarjeta del variador", day(0), "10:30", 45, top = true, note = "Medir la compuerta con el osciloscopio"))
                .put(task(32, "Comprar café", null))
                .put(task(33, "Ordenar la bodega", day(3)))
                .put(task(34, "Actualizar el inventario de refacciones", null, top = true))
                .put(task(35, "Arreglar la llave del baño", day(-2)))
                .put(task(36, "Probar Aurora en el teléfono", day(0), "18:00", 30))
                // 0.27: la lista de compras (su pestaña en la Agenda)
                .put(buy(71, "tortilla", "Panadería y tortillería", "2 kg", "Soriana"))
                .put(buy(72, "jitomate", "Frutas y verduras", "1 kg", "Soriana"))
                .put(buy(73, "aguacates", "Frutas y verduras", "4"))
                .put(buy(74, "leche deslactosada", "Lácteos y huevo", "2 litros"))
                .put(buy(75, "garrafones", "Bebidas", "3"))
                .put(buy(76, "espuma para colchón", "Hogar y ferretería", "", "Home Depot"))
                .put(buy(77, "jabón para trastes", "Limpieza")))
            .put("doing", JSONArray()
                .put(task(41, "App de bodega: pantalla de entradas", day(1), status = "doing"))
                .put(task(42, "Reporte mensual", null, status = "doing")))
            .put("done", JSONArray()
                .put(task(51, "Instalar Aurora 0.24.1", day(0), status = "done", doneAt = iso(now.minusHours(1))))
                .put(task(52, "Cambiar la batería del control", day(-1), status = "done", doneAt = iso(now.minusDays(1))))
                .put(buy(78, "café", "Despensa", "1 bolsa", status = "done", doneAt = iso(now.minusMinutes(20)))))
        return JSONObject().put("overdue", overdue).put("reminders", rs).put("done_reminders", done).put("version", 2)
            .put("tasks", tasks).put("today", today.toString()).put("now", iso(now)).toString()
    }

    private fun task(id: Int, text: String, day: String?, time: String? = null, dur: Int? = null, top: Boolean = false,
                     note: String = "", status: String = "todo", doneAt: String? = null) =
        JSONObject().put("id", id).put("text", text).put("day", day ?: JSONObject.NULL).put("time", time ?: JSONObject.NULL)
            .put("dur", dur ?: JSONObject.NULL).put("note", note).put("top", top).put("status", status)
            .put("done_at", doneAt ?: JSONObject.NULL).put("updated_at", stamp)

    private fun buy(id: Int, text: String, aisle: String, qty: String = "", store: String = "", status: String = "todo", doneAt: String? = null) =
        task(id, text, null, status = status, doneAt = doneAt).put("list", "compras").put("qty", qty).put("aisle", aisle).put("tienda", store)

    /** 0.27: «lo de siempre» (hub: GET /compras/sugerencias). */
    fun suggestions(): String = JSONObject().put("items", JSONArray()
        .put(JSONObject().put("text", "huevo").put("qty", "1 kg").put("aisle", "Lácteos y huevo").put("tienda", "").put("times", 4).put("last", day(-6)))
        .put(JSONObject().put("text", "pan de caja").put("qty", "").put("aisle", "Panadería y tortillería").put("tienda", "").put("times", 3).put("last", day(-9)))
        .put(JSONObject().put("text", "croquetas").put("qty", "2 bolsas").put("aisle", "Mascotas").put("tienda", "").put("times", 2).put("last", day(-15))))
        .toString()

    private val noteList = listOf(
        Triple(61, "Garrafón: pedir 2 el jueves", true),
        Triple(62, "Idea: que la app de bodega lea el código de barras con la cámara", false),
        Triple(63, "Medidas del cuarto: 3.20 × 2.80 m", false),
        Triple(64, "Película que recomendó Ana: «Perfect Days»", false),
        Triple(65, "Tornillos M6 × 20 para la guarda del motor (pedir 50)", true),
        Triple(66, "Preguntar al proveedor por el sensor inductivo de 12 mm", false),
    )

    fun notes(): String {
        val rich = JSONArray()
        noteList.forEachIndexed { k, (id, text, pin) ->
            rich.put(JSONObject().put("id", id).put("text", text).put("created_at", iso(now.minusDays(k.toLong() * 2 + 1)))
                .put("pin", pin).put("updated_at", JSONObject.NULL))
        }
        val plain = JSONArray().also { a -> noteList.reversed().forEach { a.put("${today.minusDays(1)}: ${it.second}") } }
        return JSONObject().put("items", plain).put("notes", rich).toString()
    }

    fun today(): String {
        val until = today.plusDays(2).atStartOfDay()
        val soon = JSONArray()
        reminders.map { it to at(it.days, it.time) }.filter { (_, d) -> d > now && d < until }.sortedBy { it.second }.take(5)
            .forEach { (r, d) -> soon.put(JSONObject().put("due", iso(d)).put("text", r.text)) }
        val late = JSONArray().put(JSONObject().put("id", 20).put("due", iso(at(-1, "18:00"))).put("text", "Enviar el reporte semanal"))
        val tasks = JSONArray().put("Revisar la tarjeta del variador").put("Comprar café").put("Ordenar la bodega")
            .put("Actualizar el inventario de refacciones").put("Arreglar la llave del baño")
        val unread = JSONArray().put("Mamá: ¿Vienes a comer el domingo?").put("Ana: Ya te mandé las fotos")
            .put("Trabajo: Mañana llega el técnico a las 9")
        val notes = JSONArray().also { a -> noteList.take(4).forEach { a.put(it.second) } }
        val done = JSONArray().put("08:35 Hecho: Revisar el compresor de la línea 2").put("10:05 Nota: Garrafón: pedir 2 el jueves")
        return JSONObject().put("overdue", late).put("overdue_count", 1).put("reminders", soon).put("tasks", tasks)
            .put("task_count", 8).put("unread", unread).put("unread_count", 5).put("notes", notes).put("done", done).toString()
    }

    fun learned(): String {
        val facts = JSONArray()
        listOf(
            "Prefiere que le diga «señor».",
            "Los avisos le sirven 10 minutos antes.",
            "El servicio del coche toca cada 10 000 km.",
            "Le gusta escuchar música mientras maneja.",
            "Los domingos come con su familia.",
        ).forEachIndexed { i, t -> facts.put(JSONObject().put("id", i + 1).put("text", t).put("at", iso(now.minusDays(10L - i)))) }
        val habits = JSONArray()
            .put(JSONObject().put("id", 1).put("label", "«música» → Spotify").put("count", 6).put("kind", "app"))
            .put(JSONObject().put("id", 2).put("label", "«mamá» → Mamá (celular)").put("count", 4).put("kind", "contact"))
            .put(JSONObject().put("id", 3).put("label", "«la junta» → 12:30").put("count", 3).put("kind", "time"))
        return JSONObject().put("facts", facts).put("habits", habits).toString()
    }

    fun connectors(): String = JSONArray()
        .put(JSONObject().put("id", "google").put("name", "Google Calendar").put("state", "on").put("detail", "Conectado"))
        .put(JSONObject().put("id", "gmail").put("name", "Gmail").put("state", "on").put("detail", "Conectado"))
        .put(JSONObject().put("id", "notion").put("name", "Notion").put("state", "warn").put("detail", "Hay que volver a iniciar sesión"))
        .put(JSONObject().put("id", "eureka").put("name", "Eureka").put("state", "off").put("detail", "Sin conexión con el teléfono"))
        .toString()

    fun priority(): String = JSONObject().put("items", JSONArray().put("Mamá").put("Ana")).toString()
}
