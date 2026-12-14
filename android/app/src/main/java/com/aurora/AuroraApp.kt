package com.aurora

import android.app.Application

/** Lo que debe existir antes que cualquier pantalla o servicio. */
class AuroraApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ChatArchive.init(this)
    }
}
