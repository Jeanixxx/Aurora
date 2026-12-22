package capturas

import org.junit.Test
import java.io.File

/** Escribe los datos de muestra en archivos, para el hub falso del emulador (android/capturas/hub_falso.py). */
class DatosDeMuestra {
    @Test fun escribir() {
        val dir = File(System.getProperty("capturas.dir") ?: "build/capturas")
        dir.mkdirs()
        mapOf("board" to Muestra.board(), "notes" to Muestra.notes(), "today" to Muestra.today(), "learned" to Muestra.learned(),
              "connectors" to Muestra.connectors(), "priority" to Muestra.priority(), "sugerencias" to Muestra.suggestions())
            .forEach { (name, body) -> File(dir, "$name.json").writeText(body) }
    }
}
