package com.aurora

import java.io.File
import java.io.OutputStream

/**
 * Escribir «todo o nada»: si la app muere a media copia, el archivo o la carpeta final nunca queda a medias (y por lo
 * tanto nunca pasa por «listo»). Se escribe aparte y se mueve a su lugar solo al terminar bien. Sin Android.
 */
object AtomicWrite {
    fun file(target: File, write: (OutputStream) -> Unit) {
        val part = File(target.parentFile, target.name + ".part")
        try {
            part.outputStream().use(write)
            if (part.length() == 0L) throw IllegalStateException("el archivo quedó vacío")
            target.delete()
            if (!part.renameTo(target)) throw IllegalStateException("no pude guardar ${target.name}")
        } finally {
            part.delete()
        }
    }

    fun dir(target: File, fill: (File) -> Unit, valid: (File) -> Boolean) {
        val part = File(target.parentFile, target.name + ".part")
        part.deleteRecursively()
        try {
            part.mkdirs()
            fill(part)
            if (!valid(part)) throw IllegalStateException("el contenido no es válido")
            target.deleteRecursively()
            if (!part.renameTo(target)) throw IllegalStateException("no pude guardar ${target.name}")
        } finally {
            part.deleteRecursively()
        }
    }
}
