package com.aurora

import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TokenCipherTest {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val cipher = TokenCipher { key }

    @Test fun roundTripReturnsTheSameToken() = assertEquals("mi-contrasena-larga", cipher.decrypt(cipher.encrypt("mi-contrasena-larga")))

    @Test fun storedFormHidesThePlainText() {
        val enc = cipher.encrypt("mi-contrasena-larga")
        assertFalse(enc.contains("contrasena"))
        assertNotEquals(enc, cipher.encrypt("mi-contrasena-larga")) // cada cifrado usa un vector distinto
    }

    @Test fun tamperedOrForeignDataIsRejectedNotCrashing() {
        val enc = cipher.encrypt("secreto-123")
        assertNull(cipher.decrypt(enc.dropLast(3) + "AAA"))
        assertNull(cipher.decrypt("basura"))
        val other = TokenCipher { KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() }
        assertNull(other.decrypt(enc))                      // otra llave (p. ej. teléfono restaurado)
    }
}
