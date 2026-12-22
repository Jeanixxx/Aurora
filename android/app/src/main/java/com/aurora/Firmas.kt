package com.aurora

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * 0.28: el certificado ACTUAL con que está firmada una app instalada (con rotación de llave, el más nuevo). Varios
 * firmantes a la vez = lista vacía: no se confía. Lo usan Eureka (EurekaIdentity) y las apps conectadas (AppLinks).
 */
object Firmas {
    @Suppress("DEPRECATION")
    fun actuales(ctx: Context, paquete: String): List<ByteArray> = runCatching {
        val pm = ctx.packageManager
        if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(paquete, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            if (info == null || info.hasMultipleSigners()) emptyList() else info.apkContentsSigners?.map { it.toByteArray() }.orEmpty()
        } else pm.getPackageInfo(paquete, PackageManager.GET_SIGNATURES).signatures?.map { it.toByteArray() }.orEmpty()
    }.getOrDefault(emptyList())

    /** Huellas SHA-256 del firmante actual. */
    fun huellas(ctx: Context, paquete: String): List<String> = actuales(ctx, paquete).map { EurekaTrust.sha256(it) }
}
