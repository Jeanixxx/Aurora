package com.aurora

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Modo coche: servicio en primer plano que escucha "Aurora" y manda la petición a POST /utterance.
 * ESQUELETO: falta elegir el motor de palabra de activación/STT/TTS (Tarea 8) y probar en el coche.
 */
class CarVoiceService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
