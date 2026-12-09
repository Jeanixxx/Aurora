package com.aurora

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Cifra y descifra la contraseña del hub con AES-GCM. La llave la pone quien lo usa: en el teléfono viene del
 * Keystore de Android (no sale del chip de seguridad); en las pruebas, una llave cualquiera.
 * Formato guardado: «v1:vector:cifrado» (cada cifrado usa un vector distinto).
 */
class TokenCipher(private val key: () -> SecretKey) {
    private val b64 = Base64.getEncoder().withoutPadding()

    fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return "v1:" + b64.encodeToString(c.iv) + ":" + b64.encodeToString(data)
    }

    /** null si el dato está alterado, no es de este formato o la llave ya no es la misma. */
    fun decrypt(stored: String): String? = try {
        val parts = stored.split(':')
        require(parts.size == 3 && parts[0] == "v1")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
            .apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.getDecoder().decode(parts[1]))) }
        String(c.doFinal(Base64.getDecoder().decode(parts[2])), Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }
}
