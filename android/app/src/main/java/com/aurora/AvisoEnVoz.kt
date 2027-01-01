package com.aurora

import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * 0.35.2: leer un recordatorio en voz alta, si Aurora está en uso (modo coche o pantalla abierta); si no, basta la notificación.
 * Si en ese momento te está escuchando, espera a que termine: si no, el micrófono la oiría a ella y lo mandaría como si lo dijeras tú.
 */
object AvisoEnVoz {
    private const val CADA_MS = 1_000L
    private const val INTENTOS = 30   // una frase dictada no dura más; después ya se vio la notificación
    private val main = Handler(Looper.getMainLooper())

    fun di(ctx: Context, text: String) {
        if (!CarVoiceService.running && !MainActivity.visible) return
        val app = ctx.applicationContext
        main.post { intenta(app, text, INTENTOS) }
    }

    private fun intenta(ctx: Context, text: String, quedan: Int) {
        if (CarBus.state == CarState.LISTENING) {
            if (quedan > 0) main.postDelayed({ intenta(ctx, text, quedan - 1) }, CADA_MS)
            return
        }
        AuroraVoice.init(ctx)
        AuroraVoice.say(text)
    }
}
