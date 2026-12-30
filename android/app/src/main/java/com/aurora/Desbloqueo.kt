package com.aurora

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * 0.35: «desbloquea, hace lo que pediste y vuelve a bloquear», solo con sus audífonos conectados. Envuelve las órdenes de [Ordenes] que
 * necesitan la pantalla: junta cómo está el teléfono, [PinDecide] decide y [PinGuardian] lo hace. Apagado por omisión. docs/pin.md.
 */
object Desbloqueo {
    /** De una en una: si llegara otra orden a medias, vería el teléfono abierto y se lo cerrarían encima. */
    fun con(ctx: Context, orden: String, hacer: () -> Pair<Boolean, String>): Pair<Boolean, String> {
        if (orden !in PinDecide.ORDENES || !PinGuardado(ctx).encendido) return hacer()
        return synchronized(this) { decide(ctx.applicationContext, orden, hacer) }
    }

    private fun decide(ctx: Context, orden: String, hacer: () -> Pair<Boolean, String>): Pair<Boolean, String> {
        val guardado = PinGuardado(ctx)
        fun sigue(porque: String?) = hacer().let { (ok, d) -> if (ok || porque == null) ok to d else false to "$d ($porque)" }
        when (guardado.sigueIgual()) {
            true -> Unit
            null -> return sigue("no desbloqueé: el almacén de llaves del teléfono no contestó")
            false -> { apaga(ctx, "Cambió la seguridad de tu teléfono: borré el PIN y apagué el desbloqueo con audífonos."); return hacer() }
        }
        val s = PinDecide.Situacion(orden, guardado.encendido, guardado.intento, bloqueado(ctx), enLlamada(ctx),
            CarActivity.visible || MainActivity.visible || Settings.canDrawOverlays(ctx), guardado.audifono, conectados(ctx), ShizukuPuente.estado(ctx))
        return when (val q = PinDecide.decide(s)) {
            is PinDecide.Que.Sigue -> sigue(q.porque)
            is PinDecide.Que.Detente -> false to q.porque
            is PinDecide.Que.Apaga -> { apaga(ctx, q.porque); hacer() }
            PinDecide.Que.Desbloquea -> {
                if (guardado.pin() == null) { apaga(ctx, "No pude leer el PIN guardado: lo borré. Escríbelo de nuevo en Conexiones."); return hacer() }
                val despierto = ctx.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aurora:desbloqueo")
                despierto.acquire(60_000)   // que no se duerma el procesador antes de volver a bloquear
                try { PinGuardian(PinTelefono(ctx, guardado)).haz(orden, hacer) } finally { runCatching { despierto.release() } }
            }
        }
    }

    /** Se apagó sola: se borra el PIN y se dice por qué, aquí y en Conexiones. */
    fun apaga(ctx: Context, porque: String) {
        PinGuardado(ctx).borra(porque)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel("pin", "Desbloqueo con audífonos", NotificationManager.IMPORTANCE_HIGH))
        nm.notify(35, Notification.Builder(ctx, "pin").setContentTitle("Desbloqueo con audífonos").setContentText(porque)
            .setStyle(Notification.BigTextStyle().bigText(porque)).setSmallIcon(android.R.drawable.ic_lock_lock).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(ctx, 35, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build())
    }

    fun bloqueado(ctx: Context) = ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** Suena, está en curso o es una llamada por internet. */
    private fun enLlamada(ctx: Context) = ctx.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL

    /** Los aparatos Bluetooth de sonido conectados ahora. */
    fun conectados(ctx: Context): List<Audifono> = ctx.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .filter { Audifonos.hay(listOf(it.type)) }.map { Audifono(it.productName?.toString().orEmpty().ifBlank { "Audífonos" }, direccion(it)) }

    private fun direccion(d: AudioDeviceInfo) = if (Build.VERSION.SDK_INT >= 28) d.address.orEmpty() else ""

    /** La fila de Conexiones. */
    fun fila(ctx: Context): Pair<String, String> = PinGuardado(ctx).let { PinDecide.fila(it.encendido, it.audifono, it.porque, ShizukuPuente.estado(ctx)) }
}

/**
 * El teléfono de verdad, por Shizuku. El PIN va a `sh` por su entrada, nunca como argumento de lo que Aurora pide. Lo que no se puede
 * evitar: `input` solo acepta el texto como argumento, así que durante la fracción de segundo que tarda en escribirlo está en los
 * argumentos de ese proceso. Ahí solo lo ven procesos con permisos de depuración (adb, Shizuku) o root: Android no le enseña a una app los
 * procesos de otra.
 */
class PinTelefono(private val ctx: Context, private val guardado: PinGuardado) : TelefonoPin {
    private val marca = "/data/local/tmp/aurora-candado-${SystemClock.elapsedRealtime()}"
    private val candado = ctx.getSystemService(KeyguardManager::class.java)
    private val inicio = ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName

    /** Corre una línea; nada de lo que imprima vuelve, ni en error. */
    private fun corre(linea: String) = ShizukuPuente.guion("$linea </dev/null >/dev/null 2>&1") != null
    private fun tecla(n: Int) = corre("input keyevent $n")
    private fun foco() = PinDecide.foco(ShizukuPuente.guion("dumpsys window 2>/dev/null | grep mCurrentFocus"))

    override fun ahora() = SystemClock.elapsedRealtime()
    override fun espera(ms: Long) = SystemClock.sleep(ms)
    override fun bloqueado() = candado.isKeyguardLocked
    override fun pidePin() = candado.isDeviceLocked
    override fun pinAlFrente() = PinDecide.esCandado(foco())

    /** Vive fuera de Aurora (lo corre el shell): si a Aurora la cierran con el teléfono abierto, él apaga la pantalla. */
    override fun centinela(poner: Boolean): Boolean =
        if (!poner) corre("rm -f $marca")
        else ShizukuPuente.guion(": > $marca && { (trap '' HUP; sleep ${PinGuardian.CENTINELA_S}; [ -f $marca ] && rm -f $marca && input keyevent 223) </dev/null >/dev/null 2>&1 & } && [ -f $marca ] && echo puesto")
            ?.trim() == "puesto"

    override fun despierta() = tecla(224)      // WAKEUP: enciende, y si ya estaba encendida no hace nada
    override fun quitaVelo() = corre("wm dismiss-keyguard")
    override fun apuntaIntento(si: Boolean) = guardado.apuntaIntento(si)
    override fun escribePin(): Boolean = guardado.pin()?.let { corre("input text $it") } ?: false   // solo números: PinGuardado no entrega otra cosa
    override fun enter() = tecla(66)
    override fun duerme() = tecla(223)         // SLEEP y no POWER: POWER puede colgar una llamada

    override fun foto(): PinDecide.Foto {
        val am = ctx.getSystemService(AudioManager::class.java)
        return PinDecide.Foto(PinDecide.esApp(foco(), ctx.packageName, inicio), am.isMusicActive, am.mode == AudioManager.MODE_IN_CALL)
    }

    override fun conLimite(ms: Long, f: () -> Pair<Boolean, String>): Pair<Boolean, String>? {
        val t = FutureTask(f)
        Thread(t).start()
        return try { t.get(ms, TimeUnit.MILLISECONDS) } catch (e: TimeoutException) { null }
    }

    override fun apagaFuncion(porque: String) = Desbloqueo.apaga(ctx, porque)
}
