package com.aurora

import java.security.MessageDigest

/** ¿Quien llama es de verdad Eureka? Se verifica por paquete y por la huella SHA-256 de su certificado. Sin Android. */
object EurekaTrust {
    const val PACKAGE = "mx.eureka.app"

    fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    fun sha256(cert: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(cert))

    private fun clean(fingerprint: String) = fingerprint.filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }.lowercase()

    /** Sin huella configurada (o mal escrita) no se confía en nadie. */
    fun matches(certSha256: String, expected: String): Boolean {
        val want = clean(expected)
        return want.length == 64 && want == clean(certSha256)
    }

    /** Solo si el uid pertenece a un único paquete y es Eureka. */
    fun isEurekaPackage(packagesOfUid: List<String>?) = packagesOfUid != null && packagesOfUid.size == 1 && packagesOfUid[0] == PACKAGE
}
