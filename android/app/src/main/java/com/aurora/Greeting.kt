package com.aurora

/** Saludo según la hora del día. Sin Android para poder probarlo en la JVM. */
object Greeting {
    fun forHour(hour: Int): String = when (hour) {
        in 5..11 -> "Buenos días"
        in 12..18 -> "Buenas tardes"
        else -> "Buenas noches"
    }
}
