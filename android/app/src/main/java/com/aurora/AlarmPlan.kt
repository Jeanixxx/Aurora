package com.aurora

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Qué alarmas poner y cuáles quitar a partir de lo que dice el hub. Las fechas son «AAAA-MM-DDTHH:MM:SS» en hora local,
 * así que se comparan como texto. Sin Android para poder probarlo en la JVM.
 */
object AlarmPlan {
    data class Item(val id: Int, val due: String, val text: String) {
        val key get() = "$id@$due"
    }

    fun toSet(wanted: List<Item>, now: String): List<Item> = wanted.filter { it.due > now }

    /** 0.25: cuántos minutos antes aparece el aviso «a punto de sonar» (Live Update). */
    const val SOON_MINUTES = 10L

    /** Cuándo mostrar el aviso «a punto de sonar»; null si ese momento ya pasó (no se avisa tarde ni de golpe). */
    fun soonAt(item: Item, now: String): String? = runCatching {
        LocalDateTime.parse(item.due).minusMinutes(SOON_MINUTES).format(ISO).takeIf { it > now }
    }.getOrNull()

    private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")

    /** Las que ya no están (borradas o con otra hora). Las que ya llegaron a su hora no se tocan: pueden estar sonando. */
    fun toCancel(old: List<Item>, wanted: List<Item>, now: String): List<Item> {
        val keys = wanted.mapTo(HashSet()) { it.key }
        return old.filter { it.due > now && it.key !in keys }
    }
}
