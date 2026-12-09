package com.aurora

/** Decide si lo que oyó el reconocedor de Vosk contiene la palabra "aurora". Sin Android para poder probarlo en la JVM. */
object WakeText {
    private val field = Regex(""""(?:partial|text)"\s*:\s*"([^"]*)"""")

    fun heardWake(json: String): Boolean {
        val said = field.find(json)?.groupValues?.get(1) ?: return false
        return said.lowercase().split(Regex("\\s+")).any { it == "aurora" }
    }
}

/** Dónde se escribe cada archivo de un ZIP: nunca fuera de la carpeta destino (protección contra rutas maliciosas). */
object SafeZip {
    /** Quita la carpeta raíz del ZIP; devuelve null si la entrada es la raíz misma o intenta salirse del destino. */
    fun relative(entryName: String): String? {
        val parts = entryName.replace('\\', '/').split('/').filter { it.isNotEmpty() }
        if (parts.size < 2) return null
        if (parts.any { it == ".." || it == "." }) return null
        return parts.drop(1).joinToString("/")
    }
}
