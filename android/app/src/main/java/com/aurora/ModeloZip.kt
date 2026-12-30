package com.aurora

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/**
 * 0.35: revisa el modelo de la palabra «Aurora» (Vosk) antes de usarlo; se bajaba y se abría sin comprobar nada. Sin Android.
 * Comprueba el tamaño, que el ZIP esté entero (índice y suma de cada archivo), que nada se escriba fuera de su carpeta, que no
 * crezca sin límite y que traiga lo que Vosk necesita. Con [huella] además debe ser exactamente ese archivo.
 */
object ModeloZip {
    const val MIN = 20_000_000L          // el publicado pesa unos 40 MB: bastante menos es una página de error o un archivo cortado
    const val MAX = 120_000_000L
    const val MAX_ABIERTO = 400_000_000L
    const val MAX_ARCHIVOS = 500
    private val FALTAN = listOf("am/final.mdl", "conf/model.conf")   // sin ellos Vosk no abre el modelo

    /** Lanza IllegalStateException con el motivo, listo para enseñarse. [anunciado]: los bytes que dijo el servidor, o -1. */
    fun revisa(zip: File, anunciado: Long = -1, huella: String? = null, min: Long = MIN, max: Long = MAX) {
        val largo = zip.length()
        check(anunciado <= 0 || largo == anunciado) { "llegó incompleto" }
        check(largo in min..max) { "no tiene el tamaño esperado" }
        check(huella == null || sha256(zip).equals(huella, ignoreCase = true)) { "no es el archivo esperado" }
        val entradas = runCatching { ZipFile(zip).use { z -> z.entries().toList() } }.getOrElse { throw IllegalStateException("el archivo está dañado") }
        check(entradas.isNotEmpty() && entradas.size <= MAX_ARCHIVOS && entradas.sumOf { maxOf(it.size, 0L) } <= MAX_ABIERTO) { "trae más de lo esperado" }
        check(entradas.none { sale(it.name) }) { "trae rutas que no debe" }
        check(entradas.map { it.name }.toSet().size == entradas.size) { "trae archivos repetidos" }
    }

    /** Extrae en [destino] (sin la carpeta raíz del ZIP). ZipInputStream comprueba la suma de cada archivo al leerlo. */
    fun extrae(zip: File, destino: File, maxAbierto: Long = MAX_ABIERTO) {
        val raiz = destino.canonicalPath + File.separator
        var total = 0L
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                check(!sale(e.name)) { "trae rutas que no debe" }
                val out = File(destino, SafeZip.relative(e.name) ?: continue)
                check(out.canonicalPath.startsWith(raiz)) { "trae rutas que no debe" }
                if (e.isDirectory) { out.mkdirs(); continue }
                out.parentFile?.mkdirs()
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = z.read(buf)
                        if (n < 0) break
                        total += n
                        check(total <= maxAbierto) { "trae más de lo esperado" }   // los tamaños que declara el ZIP pueden mentir
                        o.write(buf, 0, n)
                    }
                }
            }
        }
    }

    /** ¿La carpeta ya extraída trae lo que Vosk abre? */
    fun completo(dir: File): Boolean = FALTAN.all { File(dir, it).length() > 0 } && !File(dir, "graph").list().isNullOrEmpty()

    private fun sale(nombre: String): Boolean {
        val n = nombre.replace('\\', '/')
        return n.startsWith("/") || n.contains(':') || n.split('/').any { it == ".." }
    }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
