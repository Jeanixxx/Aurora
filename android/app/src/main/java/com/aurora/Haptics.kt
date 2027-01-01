package com.aurora

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Vibraciones con significado, para que Aurora se sienta del teléfono: cada momento tiene su patrón.
 * Escuchar: un toque. Dejó de escuchar: dos toquecitos suaves. Respuesta lista: dos suaves. Pregunta (sí/no): tres cortos. Aviso importante: largo y corto.
 */
object Haptics {
    enum class Kind(val timings: LongArray, val amps: IntArray) {
        LISTEN(longArrayOf(0, 18), intArrayOf(0, 140)),
        CIERRA(longArrayOf(0, 12, 70, 12), intArrayOf(0, 60, 0, 40)),
        REPLY(longArrayOf(0, 14, 70, 14), intArrayOf(0, 90, 0, 120)),
        ASK(longArrayOf(0, 16, 60, 16, 60, 16), intArrayOf(0, 140, 0, 140, 0, 140)),
        ALERT(longArrayOf(0, 220, 120, 60), intArrayOf(0, 200, 0, 160)),
        TAP(longArrayOf(0, 10), intArrayOf(0, 110)),
    }

    @Volatile var enabled = true
        private set

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE)

    /** Se lee al arrancar el proceso ([AuroraApp]), también si lo arranca el botón de los audífonos; el ajuste vive en Conexiones. */
    fun load(ctx: Context) { enabled = prefs(ctx).getBoolean("haptics", true) }

    fun set(ctx: Context, on: Boolean) {
        enabled = on
        prefs(ctx).edit().putBoolean("haptics", on).apply()
    }

    private fun vibrator(ctx: Context): Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun play(ctx: Context, kind: Kind) {
        if (!enabled) return
        runCatching {
            val v = vibrator(ctx) ?: return
            if (!v.hasVibrator()) return
            val effect = if (v.hasAmplitudeControl()) VibrationEffect.createWaveform(kind.timings, kind.amps, -1)
            else VibrationEffect.createWaveform(kind.timings, -1)
            v.vibrate(effect)
        }
    }
}
