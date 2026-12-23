package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 0.32: los colores de la interfaz (app.css) se leen de día y de noche, y lo que trae la app no pide nada de internet. */
class InterfazEstiloTest {
    private val dir = File("src/main/assets/interfaz").takeIf { it.exists() } ?: File("app/src/main/assets/interfaz")
    private val css = File(dir, "app.css").readText()

    private fun tema(n: String): Map<String, Int> {
        val b = css.substringAfter("#app[data-theme-app=\"$n\"]").substringBefore("}")
        return Regex("--([a-z0-9]+): #([0-9A-Fa-f]{6})").findAll(b).associate { it.groupValues[1] to (0xFF000000 or it.groupValues[2].toLong(16)).toInt() }
    }

    @Test fun losTextosSeLeenEnLosDosTemas() {
        val pares = listOf("ink" to "bg", "ink" to "surf", "ink" to "surf2", "ink" to "bar", "mist" to "bg", "mist" to "surf", "mist" to "surf2", "mist" to "bar", "mint" to "bg", "lilac" to "bg",
            "lilac" to "surf", "lilac" to "bar", "bad" to "bg", "bad" to "surf2", "warn" to "surf", "peach" to "bg", "done" to "bg", "onfill" to "fill", "bg" to "ink")
        for (n in listOf("noche", "dia")) { val t = tema(n); for ((a, b) in pares) { val r = Contrast.ratio(t.getValue(a), t.getValue(b)); assertTrue("$n: $a sobre $b da ${"%.2f".format(r)}", r >= 4.5) } }
    }

    @Test fun todoVieneDentroDeLaApp() {
        val html = File(dir, "index.html").readText()
        assertTrue(html.contains("default-src 'none'"))
        Regex("(?:src|href)=\"([^\"]+)\"").findAll(html).filterNot { it.groupValues[1].startsWith("data:") }.forEach { assertTrue("falta ${it.groupValues[1]}", File(dir, it.groupValues[1]).exists()) }
        dir.listFiles()!!.filter { it.extension in setOf("js", "css", "html") }.forEach { f ->
            assertEquals("${f.name} pide algo de fuera", emptyList<String>(), Regex("""(?:url\(|fetch\(|import\()\s*['"]?https?:[^)]*""").findAll(f.readText()).map { it.value }.toList())
        }
    }
}
