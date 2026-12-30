package com.aurora

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/**
 * 0.35: los chats que se pueden contestar desde su notificación, con su app. Un mensaje solo sale si el nombre es EXACTAMENTE el del
 * chat (sin contar mayúsculas, acentos ni espacios de más): «Ana» nunca acaba en «Fiesta de Ana». Si dos chats se llaman igual, en
 * dos apps o en la misma, tampoco adivina: dice cuáles son. Sin Android; [T] es la notificación.
 */
class Chats<T>(private val reloj: () -> Long = System::currentTimeMillis) {
    /** [hilo]: el número con que la app distingue sus chats (shortcutId), si lo da. [quitada]: cuándo desapareció el aviso, o 0. */
    data class Chat(val app: String, val nombre: String, val grupo: Boolean, val hilo: String? = null, val quitada: Long = 0)

    sealed class Eleccion<out T> {
        data class Uno<T>(val clave: String, val chat: Chat, val valor: T) : Eleccion<T>()
        /** Varios se llaman exactamente así. */
        data class Varios(val chats: List<Chat>) : Eleccion<Nothing>()
        /** Ninguno se llama así; [parecidos], para que la persona diga cuál. */
        data class Ninguno(val parecidos: List<Chat>) : Eleccion<Nothing>()
    }

    private class Fila<T>(val chat: Chat, val valor: T)

    private val filas = LinkedHashMap<String, Fila<T>>()   // por la clave de la notificación, de la más vieja a la más nueva

    /** Llegó (o cambió) la notificación [clave]. */
    @Synchronized fun guarda(clave: String, chat: Chat, valor: T) {
        filas.remove(clave)
        filas[clave] = Fila(chat.copy(quitada = 0), valor)
        while (filas.size > TOPE) filas.remove(filas.keys.first())
    }

    /** Ya no sirve para contestar (caducó, o perdió su botón). */
    @Synchronized fun olvida(clave: String) { filas.remove(clave) }

    /** Desapareció de la barra. Al leer un mensaje la app quita su aviso, pero su «Responder» todavía sirve un rato: ver [GRACIA]. */
    @Synchronized fun quita(clave: String) {
        val f = filas[clave] ?: return
        if (f.chat.quitada == 0L) filas[clave] = Fila(f.chat.copy(quitada = reloj()), f.valor)
    }

    /** Lo que hay ahora en la barra: lo demás se da por quitado. */
    @Synchronized fun barra(claves: Set<String>) { filas.keys.filter { it !in claves }.forEach { quita(it) } }

    private fun limpia() { filas.values.removeAll { it.chat.quitada > 0 && reloj() - it.chat.quitada > GRACIA } }

    /** Los chats distintos, del más nuevo al más viejo. Varios avisos de un mismo chat cuentan como uno: el más nuevo que siga en la barra. */
    private fun distintos(): List<Map.Entry<String, Fila<T>>> {
        limpia()
        val nuevos = filas.entries.reversed().sortedBy { it.value.chat.quitada > 0 }   // los que siguen en la barra, primero
        val salen = mutableListOf<Map.Entry<String, Fila<T>>>()
        for (e in nuevos) if (salen.none { mismo(it.value.chat, e.value.chat) }) salen += e
        return salen
    }

    private fun mismo(a: Chat, b: Chat) =
        a.app == b.app && a.grupo == b.grupo && plano(a.nombre) == plano(b.nombre) && (a.hilo == null || b.hilo == null || a.hilo == b.hilo)

    /** A qué chat va un mensaje. [app]: el paquete, o vacío si no se dijo. */
    @Synchronized fun elige(nombre: String, app: String = ""): Eleccion<T> {
        val q = plano(nombre)
        val todos = distintos().filter { app.isBlank() || it.value.chat.app == app }
        val exactos = if (q.isEmpty()) emptyList() else todos.filter { plano(it.value.chat.nombre) == q }
        return when (exactos.size) {
            1 -> exactos[0].let { Eleccion.Uno(it.key, it.value.chat, it.value.valor) }
            0 -> { val p = ContactMatch.parecidos(nombre, todos.map { it.value.chat.nombre }); Eleccion.Ninguno(todos.map { it.value.chat }.filter { it.nombre in p }.take(5)) }
            else -> Eleccion.Varios(exactos.map { it.value.chat })
        }
    }

    @Synchronized fun lista(): List<Chat> = distintos().map { it.value.chat }

    companion object {
        const val TOPE = 200
        const val GRACIA = 30 * 60_000L

        private val CUENTA = Regex("\\s*\\(\\d+ (mensajes?|messages?|nuevos?|new)( [a-z]+)?\\)$")   // WhatsApp agrega «(3 mensajes)» al nombre del grupo

        /** Para comparar nombres: sin mayúsculas, acentos, espacios de más ni la cuenta de mensajes. */
        fun plano(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("[\\p{Mn}\\p{Cf}]+"), "").lowercase()
                .replace(Regex("[\\s\\p{Z}]+"), " ").trim().replace(CUENTA, "").trim()

        /** «Fiesta de Ana (grupo, WhatsApp)». */
        fun dice(c: Chat, app: String): String = "${c.nombre} (${if (c.grupo) "grupo, " else ""}$app)"

        /** Por qué no se envió, con los candidatos para elegir; [app] da el nombre visible de un paquete. */
        fun motivo(nombre: String, e: Eleccion<*>, app: (String) -> String): String = when (e) {
            is Eleccion.Uno<*> -> ""
            is Eleccion.Varios -> "hay varios chats que se llaman «$nombre»: ${e.chats.joinToString("; ") { dice(it, app(it.app)) }}. No envié nada; dime de cuál app o cuál es"
            is Eleccion.Ninguno ->
                if (e.parecidos.isEmpty()) "no tengo una notificación reciente de «$nombre» con botón de responder. Solo puedo responder a un mensaje que acaba de llegar"
                else "no hay un chat que se llame exactamente «$nombre». Parecidos: ${e.parecidos.joinToString("; ") { dice(it, app(it.app)) }}. No envié nada; dime cuál es"
        }

        /** Lo que contesta la orden «chats». */
        fun json(l: List<Chat>, app: (String) -> String): String = JSONArray().also { a ->
            l.forEach { a.put(JSONObject().put("chat", it.nombre).put("app", it.app).put("app_name", app(it.app)).put("group", it.grupo)) }
        }.toString()
    }
}
