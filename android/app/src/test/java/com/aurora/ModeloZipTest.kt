package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 0.35: el modelo de la palabra «Aurora» se revisa antes de usarlo. */
class ModeloZipTest {
    private val dir = Files.createTempDirectory("mz").toFile()
    private val bueno = listOf("vosk/" to "", "vosk/am/final.mdl" to "m".repeat(5000), "vosk/conf/model.conf" to "c", "vosk/graph/Gr.fst" to "g")

    private fun zip(vararg e: Pair<String, String>, nombre: String = "a.zip") = File(dir, nombre).also { f ->
        ZipOutputStream(f.outputStream()).use { z -> e.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }
    private fun motivo(f: () -> Unit) = runCatching(f).exceptionOrNull()?.message
    private fun revisa(f: File, anunciado: Long = -1, huella: String? = null) = ModeloZip.revisa(f, anunciado, huella, min = 10)

    @Test fun unModeloEnteroPasaYQuedaListo() {
        val z = zip(*bueno.toTypedArray())
        revisa(z, z.length(), ModeloZip.sha256(z))
        val out = File(dir, "modelo").apply { mkdirs() }
        ModeloZip.extrae(z, out)
        assertTrue(ModeloZip.completo(out))
        assertEquals(5000, File(out, "am/final.mdl").length())
    }

    @Test fun cortadoCambiadoOChicoNoPasa() {
        val z = zip(*bueno.toTypedArray())
        assertEquals("llegó incompleto", motivo { revisa(z, z.length() + 1) })
        assertEquals("no tiene el tamaño esperado", motivo { ModeloZip.revisa(z) })   // una página de error pesa mucho menos que el modelo
        assertEquals("no es el archivo esperado", motivo { revisa(z, huella = "00".repeat(32)) })
        val cortado = File(dir, "c.zip").apply { writeBytes(z.readBytes().copyOf(z.length().toInt() - 40)) }
        assertEquals("el archivo está dañado", motivo { revisa(cortado) })
        assertEquals("el archivo está dañado", motivo { revisa(File(dir, "h.zip").apply { writeText("<html>".repeat(20)) }) })
    }

    @Test fun unArchivoAlteradoPorDentroNoSeExtrae() {
        val z = zip(*bueno.toTypedArray())
        val b = z.readBytes()
        val i = String(b, Charsets.ISO_8859_1).indexOf("am/final.mdl") + "am/final.mdl".length + 4
        b[i] = (b[i] + 1).toByte()
        val malo = File(dir, "m.zip").apply { writeBytes(b) }
        assertTrue(runCatching { ModeloZip.extrae(malo, File(dir, "x").apply { mkdirs() }) }.isFailure)
    }

    @Test fun nadaSeEscribeFueraDeSuCarpeta() {
        for (n in listOf("vosk/../../fuera.txt", "/etc/fuera.txt", "vosk\\..\\..\\fuera.txt", "C:/fuera.txt")) {
            val z = zip(*bueno.toTypedArray(), n to "x", nombre = "f.zip")
            assertEquals(n, "trae rutas que no debe", motivo { revisa(z) })
            assertEquals(n, "trae rutas que no debe", motivo { ModeloZip.extrae(z, File(dir, "y").apply { mkdirs() }) })
        }
        assertFalse(File(dir, "fuera.txt").exists())
    }

    @Test fun unZipQueCreceSinLimiteSeDetiene() {
        val z = zip("vosk/am/final.mdl" to "0".repeat(300_000), nombre = "b.zip")
        assertEquals("trae más de lo esperado", motivo { ModeloZip.extrae(z, File(dir, "z").apply { mkdirs() }, maxAbierto = 100_000) })
    }

    @Test fun sinLoQueVoskNecesitaNoEstaListo() {
        val out = File(dir, "w").apply { mkdirs() }
        ModeloZip.extrae(zip("vosk/am/final.mdl" to "m", nombre = "w.zip"), out)
        assertFalse(ModeloZip.completo(out))
    }
}
