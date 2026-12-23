package com.aurora

/** Qué muestra la pantalla del modo coche en cada estado. Sin Android para poder probarlo. */
object CarScreen {
    /** ¿Te está escuchando? Lo dice TalkBack; la esfera se ve siempre (0.32) y su movimiento cuenta lo demás. */
    fun symbolVisible(s: CarState) = s == CarState.LISTENING

    /** 0.32: la frase de la pantalla, las mismas de la interfaz (aurora.js, CARSAY): lo que está diciendo o, si no, qué espera. */
    fun phrase(s: CarState, live: String, last: String): String = when (s) {
        CarState.WAITING -> "Diga «Aurora»."
        CarState.LISTENING -> "Lo escucho"
        CarState.THINKING -> "Un momento"
        CarState.SPEAKING -> live.ifEmpty { last }
        CarState.STOPPED -> ""
    }

    fun orb(s: CarState): OrbState = when (s) {
        CarState.LISTENING -> OrbState.LISTENING
        CarState.THINKING -> OrbState.THINKING
        CarState.SPEAKING -> OrbState.SPEAKING
        else -> OrbState.IDLE
    }
}

/** Puente entre el servicio del modo coche y su pantalla. */
object CarBus {
    @Volatile var state: CarState = CarState.STOPPED
        private set
    @Volatile var listener: ((CarState) -> Unit)? = null

    /** La respuesta que se está diciendo ahora, frase por frase (vacía fuera de una respuesta en vivo). */
    @Volatile var live: String = ""
        private set

    fun publish(s: CarState) { state = s; listener?.invoke(s) }

    fun startLive() { live = "" }
    fun addLive(sentence: String) { live = (live + " " + sentence).trim(); listener?.invoke(state) }
}
