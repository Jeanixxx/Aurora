package com.aurora

import android.content.Context
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/**
 * 0.31 (fase 4 del plan): Shizuku, las llaves de mantenimiento sin root. Shizuku (app aparte) corre con los permisos de la
 * depuración y le presta a Aurora el poder de correr comandos de sistema, solo los de [AjustesTelefono]. Hay que
 * encenderlo otra vez después de cada reinicio del teléfono (así funciona Shizuku sin root).
 */
object ShizukuPuente {
    const val PAQUETE = "moe.shizuku.privileged.api"
    private const val PEDIDO = 31

    fun estado(ctx: Context): AjustesTelefono.Estado {
        val instalado = runCatching { ctx.packageManager.getPackageInfo(PAQUETE, 0) }.isSuccess
        if (!instalado) return AjustesTelefono.Estado.SIN_SHIZUKU
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return AjustesTelefono.Estado.APAGADO
        val ok = runCatching { !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
        return if (ok) AjustesTelefono.Estado.LISTO else AjustesTelefono.Estado.SIN_PERMISO
    }

    /** Shizuku enseña su propia ventana de permiso; [listo] se llama con true si Jean dijo que sí. */
    fun pedirPermiso(listo: (Boolean) -> Unit) {
        val oido = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                if (requestCode != PEDIDO) return
                Shizuku.removeRequestPermissionResultListener(this)
                listo(grantResult == PackageManager.PERMISSION_GRANTED)
            }
        }
        runCatching {
            Shizuku.addRequestPermissionResultListener(oido)
            Shizuku.requestPermission(PEDIDO)
        }.onFailure { listo(false) }
    }

    /** La orden «ajuste» del hub (ya preguntada si hacía falta). Devuelve (ok, detalle) para el acuse. */
    fun aplicar(ctx: Context, ajuste: String, valor: String): Pair<Boolean, String> {
        val comandos = AjustesTelefono.comandos(ajuste, valor) ?: return false to "no sé cambiar $ajuste a $valor"
        when (estado(ctx)) {
            AjustesTelefono.Estado.LISTO -> Unit
            AjustesTelefono.Estado.SIN_SHIZUKU -> return false to "no_shizuku: Shizuku no está instalado"
            AjustesTelefono.Estado.APAGADO -> return false to "no_shizuku: Shizuku no está encendido"
            AjustesTelefono.Estado.SIN_PERMISO -> return false to "no_shizuku: Aurora no tiene permiso en Shizuku"
        }
        for (c in comandos) {
            val (codigo, salida) = correr(c)
            if (codigo != 0) return false to "el teléfono no aceptó «${c.joinToString(" ")}» ($codigo${if (salida.isNotBlank()) ": ${salida.take(120)}" else ""})"
        }
        return true to "ok"
    }

    /**
     * Shizuku 13 dejó privado newProcess (pide usar un servicio propio); para comandos de una línea basta con llamarlo
     * directo. Si una versión futura lo quita, esto falla con un mensaje claro y nada más.
     */
    private fun correr(cmd: List<String>): Pair<Int, String> = try {
        val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
        m.isAccessible = true
        val p = m.invoke(null, cmd.toTypedArray(), null, null) as Process
        val salida = (p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()).trim()
        p.waitFor() to salida
    } catch (e: Exception) {
        -1 to (e.cause?.message ?: e.message ?: e.javaClass.simpleName)
    }
}
