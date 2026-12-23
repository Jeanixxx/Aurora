package com.aurora

import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants as H
import android.view.View

/**
 * 0.32: la vibración de cada gesto de la interfaz (los pide base.js con hap('…')). Los sencillos usan las constantes del sistema,
 * que cada teléfono afina a su motor y respetan el ajuste de vibración al tocar; escuchar, contestar y preguntar siguen siendo los
 * de siempre ([Haptics]). Si la vibración está apagada en «Tú y Aurora», nada vibra.
 */
object Vibra {
    private val nuevo = Build.VERSION.SDK_INT >= 34

    fun tocar(v: View, gesto: String) {
        if (!Haptics.enabled) return
        when (gesto) {
            "tic" -> v.performHapticFeedback(if (nuevo) H.SEGMENT_FREQUENT_TICK else H.CLOCK_TICK)
            "tac" -> v.performHapticFeedback(if (nuevo) H.SEGMENT_TICK else H.CLOCK_TICK)
            "toque" -> v.performHapticFeedback(H.VIRTUAL_KEY)
            "toma" -> v.performHapticFeedback(H.LONG_PRESS)
            "alza" -> v.performHapticFeedback(if (nuevo) H.DRAG_START else H.LONG_PRESS)
            "entra" -> v.performHapticFeedback(if (nuevo) H.GESTURE_THRESHOLD_ACTIVATE else H.VIRTUAL_KEY)
            "sale" -> v.performHapticFeedback(if (nuevo) H.GESTURE_THRESHOLD_DEACTIVATE else H.CLOCK_TICK)
            "listo" -> v.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) H.CONFIRM else H.VIRTUAL_KEY)
            "borra" -> v.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) H.REJECT else H.LONG_PRESS)
            "si" -> v.performHapticFeedback(if (nuevo) H.TOGGLE_ON else H.VIRTUAL_KEY)
            "no" -> v.performHapticFeedback(if (nuevo) H.TOGGLE_OFF else H.CLOCK_TICK)
            "oye" -> Haptics.play(v.context, Haptics.Kind.LISTEN)
            "habla" -> Haptics.play(v.context, Haptics.Kind.REPLY)
            "pide" -> Haptics.play(v.context, Haptics.Kind.ASK)
            "abre" -> abrir(v)
        }
    }

    // Números de las primitivas (Composition.PRIMITIVE_*): se comprueba que el motor las tenga antes de usarlas.
    private const val CLIC = 1
    private const val SUBE = 5

    /** Al abrir: una subida suave y un clic, como algo que despierta. */
    private fun abrir(v: View) {
        val motor = v.context.getSystemService(Vibrator::class.java) ?: return
        if (!motor.hasVibrator() || !v.isHapticFeedbackEnabled) return
        val efecto = if (Build.VERSION.SDK_INT >= 30 && motor.areAllPrimitivesSupported(SUBE, CLIC))
            VibrationEffect.startComposition().addPrimitive(SUBE, .6f).addPrimitive(CLIC, .9f).compose()
        else VibrationEffect.createWaveform(longArrayOf(0, 4, 26, 7, 22, 11, 18, 24), -1)
        if (Build.VERSION.SDK_INT >= 33) motor.vibrate(efecto, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        else motor.vibrate(efecto)
    }
}
