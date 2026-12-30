package com.aurora

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * 0.35: dónde vive el PIN de «desbloquear con mis audífonos»: cifrado en este teléfono, con una llave del Keystore que no se puede sacar.
 * No se manda al hub, no se le pasa a la interfaz, no se escribe en registros y no sale en ningún mensaje.
 *
 * Son dos llaves. La que cifra el PIN debe servir con el teléfono bloqueado (para eso es). La otra, el testigo, no cifra nada: pide la
 * pantalla segura, y Android la invalida para siempre si se quita o se restablece. Al ver el testigo invalidado, el PIN se borra.
 * Cambiar un PIN por otro no invalida llaves: en ese caso el viejo se escribe una vez, no abre, y ahí se borra (ver [PinGuardian]).
 */
@SuppressLint("ApplySharedPref")   // se guarda al momento: Android puede cerrar a Aurora enseguida
class PinGuardado(ctx: Context) {
    private val app = ctx.applicationContext
    private val p: SharedPreferences get() = app.getSharedPreferences("aurora_pin", Context.MODE_PRIVATE)
    private val cifra = TokenCipher { llave(PIN) ?: crea(PIN, testigo = false) }

    val encendido get() = p.contains("pin")
    val intento get() = p.getBoolean("intento", false)
    /** Por qué se apagó sola, para la fila de Conexiones. */
    val porque get() = p.getString("porque", null).orEmpty()
    val audifono: Audifono? get() = p.getString("audifono", null)?.let { Audifono(it, p.getString("direccion", null).orEmpty()) }

    /** Solo para escribirlo en la pantalla de bloqueo. null: el dato no abre con esta llave. */
    fun pin(): String? = p.getString("pin", null)?.let { cifra.decrypt(it) }?.takeIf { PinDecide.valido(it) }

    /** false si el Keystore no quiso: nunca se guarda sin cifrar. */
    fun guarda(pin: String, a: Audifono): Boolean {
        borra("")
        return runCatching {
            crea(TESTIGO, testigo = true)
            check(sigueIgual() == true)
            p.edit().putString("pin", cifra.encrypt(pin)).putString("audifono", a.nombre).putString("direccion", a.direccion).commit()
        }.getOrDefault(false).also { if (!it) borra("") }
    }

    fun apuntaIntento(si: Boolean): Boolean = p.edit().putBoolean("intento", si).commit()

    fun borra(porque: String) {
        p.edit().clear().apply { if (porque.isNotEmpty()) putString("porque", porque) }.commit()
        runCatching { almacen().apply { deleteEntry(PIN); deleteEntry(TESTIGO) } }
    }

    /** ¿La seguridad del teléfono es la de cuando se guardó? false: cambió. null: ahora no se puede saber. */
    fun sigueIgual(): Boolean? {
        if (app.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == false) return false
        return try {
            val k = llave(TESTIGO) ?: return false   // Android también puede borrarla en vez de invalidarla
            Cipher.getInstance(AES).init(Cipher.ENCRYPT_MODE, k)
            true
        } catch (e: KeyPermanentlyInvalidatedException) { false } catch (e: UserNotAuthenticatedException) { true } catch (e: Exception) { null }
    }

    private fun almacen() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun llave(alias: String) = almacen().getKey(alias, null) as? SecretKey

    private fun crea(alias: String, testigo: Boolean): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
        init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256)
            .apply {
                if (testigo) {
                    setUserAuthenticationRequired(true)
                    if (Build.VERSION.SDK_INT >= 30) setUserAuthenticationParameters(0, KeyProperties.AUTH_DEVICE_CREDENTIAL or KeyProperties.AUTH_BIOMETRIC_STRONG)
                    else @Suppress("DEPRECATION") setUserAuthenticationValidityDurationSeconds(1)
                }
            }.build())
    }.generateKey()

    private companion object {
        const val PIN = "aurora_pin"
        const val TESTIGO = "aurora_pin_testigo"
        const val AES = "AES/GCM/NoPadding"
    }
}
