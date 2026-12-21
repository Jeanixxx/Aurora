package com.aurora

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** ¿La app que dice ser Eureka lo es? Paquete único + huella SHA-256 de su certificado actual. Lo usan el puente y la captura. */
object EurekaIdentity {
    enum class Verdict { TRUSTED, NOT_EUREKA, NO_FINGERPRINT }

    private const val AUTHORITY = "mx.eureka.app.capture"

    /** La huella que se compiló dentro de Aurora (-PeurekaSha256); vacía = todavía no configurada. */
    fun expected(ctx: Context): String = runCatching {
        ctx.packageManager.getApplicationInfo(ctx.packageName, PackageManager.GET_META_DATA).metaData?.getString("eureka_sha256")
    }.getOrNull().orEmpty()

    /** Para quien llama por el puente: su uid debe ser solo de Eureka. */
    fun caller(ctx: Context, uid: Int): Verdict =
        if (!EurekaTrust.isEurekaPackage(ctx.packageManager.getPackagesForUid(uid)?.toList())) Verdict.NOT_EUREKA else installed(ctx)

    /** Para escribirle: Eureka instalada, dueña de su proveedor y con la firma esperada. */
    fun provider(ctx: Context): Verdict {
        val owner = runCatching { ctx.packageManager.resolveContentProvider(AUTHORITY, 0)?.packageName }.getOrNull()
        return if (owner != EurekaTrust.PACKAGE) Verdict.NOT_EUREKA else installed(ctx)
    }

    private fun installed(ctx: Context): Verdict {
        val want = expected(ctx)
        if (!EurekaTrust.matches(want, want)) return Verdict.NO_FINGERPRINT
        val certs = signers(ctx)
        return if (certs.size == 1 && EurekaTrust.matches(EurekaTrust.sha256(certs[0]), want)) Verdict.TRUSTED else Verdict.NOT_EUREKA
    }

    /**
     * 0.26: la huella de la Eureka instalada, para copiarla desde el panel y ponerla en la variable EUREKA_SHA256 de GitHub
     * (sin ella Aurora no le confía ideas). null si Eureka no está o tiene varios firmantes. Es un dato público del certificado.
     */
    fun installedFingerprint(ctx: Context): String? = signers(ctx).singleOrNull()?.let { EurekaTrust.sha256(it) }

    /** El firmante ACTUAL (con rotación de llave, el más nuevo); varios firmantes a la vez = no se confía. */
    @Suppress("DEPRECATION")
    private fun signers(ctx: Context): List<ByteArray> = runCatching {
        val pm = ctx.packageManager
        if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(EurekaTrust.PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            if (info == null || info.hasMultipleSigners()) emptyList() else info.apkContentsSigners?.map { it.toByteArray() }.orEmpty()
        } else pm.getPackageInfo(EurekaTrust.PACKAGE, PackageManager.GET_SIGNATURES).signatures?.map { it.toByteArray() }.orEmpty()
    }.getOrDefault(emptyList())
}
