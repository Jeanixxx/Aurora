package com.aurora

/**
 * Qué alarmas poner y cuáles quitar a partir de lo que dice el hub. Las fechas son «AAAA-MM-DDTHH:MM:SS» en hora local,
 * así que se comparan como texto. Sin Android para poder probarlo en la JVM.
 */
object AlarmPlan {
    data class Item(val id: Int, val due: String, val text: String) {
        val key get() = "$id@$due"
    }

    fun toSet(wanted: List<Item>, now: String): List<Item> = wanted.filter { it.due > now }

    /** Las que ya no están (borradas o con otra hora). Las que ya llegaron a su hora no se tocan: pueden estar sonando. */
    fun toCancel(old: List<Item>, wanted: List<Item>, now: String): List<Item> {
        val keys = wanted.mapTo(HashSet()) { it.key }
        return old.filter { it.due > now && it.key !in keys }
    }
}
