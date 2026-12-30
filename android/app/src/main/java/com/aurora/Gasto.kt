package com.aurora

import org.json.JSONObject

/**
 * 0.35: cuánto se puede gastar hoy (`GET /finanzas` del hub): {today, until, line}. Aquí solo se decide cuándo preguntar y qué
 * respuesta sirve. Sin Android; quien pregunta y enseña es [Hoy].
 */
object Gasto {
    const val CADA_MS = 15 * 60_000L
    const val REINTENTA_MS = 60_000L   // si no se pudo llegar al hub, no se insiste en cada vuelta a la pantalla

    /** Lo que sirve de la respuesta, o null (hub viejo, error, Ábaco apagada). [day]: para saber mañana que ya no vale. */
    fun lee(cuerpo: String, hoy: String): JSONObject? {
        val o = runCatching { JSONObject(cuerpo) }.getOrNull() ?: return null
        val hasta = o.optString("until")
        if (!o.has("today") || o.isNull("today") || !Regex("\\d{4}-\\d{2}-\\d{2}").matches(hasta)) return null
        return JSONObject().put("today", o.get("today")).put("until", hasta).put("line", if (o.isNull("line")) "" else o.optString("line")).put("day", hoy)
    }

    /** Lo guardado solo sirve si es de hoy: lo de ayer sería un dato falso. */
    fun deHoy(guardado: String?, hoy: String): JSONObject? =
        guardado?.let { runCatching { JSONObject(it) }.getOrNull() }?.takeIf { it.optString("day") == hoy && it.has("today") }

    /** Cuándo toca preguntar: una vez cada 15 minutos, al cambiar el día, o en cuanto se anotó algo en Ábaco. Una pregunta a la vez. */
    class Turno {
        private var ultima = Long.MIN_VALUE
        private var espera = CADA_MS
        private var dia = ""
        private var cambio = false
        private var enCamino = false

        /** true: pregunta ahora (y luego avisa con [llego]). [ms]: un reloj que no retrocede. */
        @Synchronized fun toca(ms: Long, hoy: String): Boolean {
            if (enCamino) return false
            if (!cambio && hoy == dia && ultima != Long.MIN_VALUE && ms - ultima < espera) return false
            enCamino = true; cambio = false; dia = hoy
            return true
        }

        /** [alcanzo]: el hub contestó algo, aunque fuera que no conoce la ruta. */
        @Synchronized fun llego(ms: Long, alcanzo: Boolean) { enCamino = false; ultima = ms; espera = if (alcanzo) CADA_MS else REINTENTA_MS }

        /**
         * Se anotó o se deshizo algo en Ábaco: lo que se enseña ya no es cierto. [seguro] = false: pudo ser solo una consulta; con una
         * pregunta en camino se ignora, porque quizá la hizo el hub para contestarla (si no, preguntaría sin fin).
         */
        @Synchronized fun cambio(seguro: Boolean = true) { if (seguro || !enCamino) cambio = true }
        val pendiente: Boolean @Synchronized get() = cambio
    }

    val turno = Turno()   // uno para toda la app: cerrar y abrir la pantalla no pregunta otra vez
    /** La pantalla de Hoy, si está a la vista. */
    @Volatile var alCambiar: (() -> Unit)? = null

    /** Una orden del hub salió bien: si pudo mover el dinero de Ábaco, se vuelve a preguntar. */
    fun hecha(tipo: String, app: String) {
        val anota = tipo == "abaco_add" || tipo == "abaco_undo"
        if (!anota && !(tipo == "app_run" && app == "abaco")) return
        turno.cambio(seguro = anota)
        if (turno.pendiente) alCambiar?.invoke()
    }
}
