package com.aurora

/** Qué muestra la pantalla del modo coche en cada estado. Sin Android para poder probarlo. */
object CarScreen {
    /** El símbolo grande solo existe mientras Aurora te escucha; en cualquier otro momento desaparece. */
    fun symbolVisible(s: CarState) = s == CarState.LISTENING

    fun label(s: CarState): String = when (s) {
        CarState.WAITING -> "Di «Aurora»"
        CarState.LISTENING -> "Te escucho"
        CarState.THINKING -> "Pensando…"
        CarState.SPEAKING -> "Toca para callarme"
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
