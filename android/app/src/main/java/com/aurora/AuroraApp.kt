package com.aurora

import android.app.Application
import android.content.ComponentCallbacks2

/** Lo que debe existir antes que cualquier pantalla o servicio. */
class AuroraApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ChatArchive.init(this)
        Haptics.load(this)
    }

    // 0.29: Whisper ocupa unos 300 MB mientras está cargado; si Aurora queda atrás o Android pide memoria, se suelta
    // (la siguiente frase sin internet lo vuelve a cargar en 1 o 2 segundos)
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && !CarVoiceService.activo) OwnEar.release()
    }
}
