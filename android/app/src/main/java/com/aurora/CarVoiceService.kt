package com.aurora

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Modo coche: servicio en primer plano con micrófono. Espera la palabra "Aurora" y atiende un turno de voz
 * manos libres. Si Android lo detiene, no se reinicia solo (lo indica la notificación y el panel de la app).
 */
class CarVoiceService : Service() {
    private var session: CarSession? = null
    private var speaker: TtsSpeaker? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { shutdown(); return START_NOT_STICKY }
        if (session != null) return START_NOT_STICKY
        HubClient.load(this)
        startForegroundCompat(note("Di «Aurora»")) // Android exige entrar en primer plano de inmediato
        val missing = CarPrefs.missing(this)
        if (missing != null) {
            CarPrefs.setLastError(this, missing)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        CarPrefs.setLastError(this, "")
        val tts = TtsSpeaker(this).also { speaker = it }
        val s = CarSession(
            PorcupineWake(this) { problem ->
                CarPrefs.setLastError(this, problem)
                shutdown()
            },
            AndroidSpeech(this), HubAdapter(), tts, FocusAdapter(this), ToneCue(),
        ) { state -> update(state) }
        session = s
        running = true
        s.start()
        return START_NOT_STICKY
    }

    private fun update(state: CarState) {
        val text = when (state) {
            CarState.WAITING -> "Di «Aurora»"
            CarState.LISTENING -> "Te escucho…"
            CarState.THINKING -> "Pensando…"
            CarState.SPEAKING -> "Hablando…"
            CarState.STOPPED -> return
        }
        getSystemService(NotificationManager::class.java).notify(ID, note(text))
    }

    private fun shutdown() {
        session?.stop()
        session = null
        speaker?.shutdown()
        speaker = null
        running = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (session != null) shutdown()
        running = false
        super.onDestroy()
    }

    private fun startForegroundCompat(n: Notification) {
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(ID, n)
    }

    private fun note(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Modo coche", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, CarVoiceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("Aurora, modo coche")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Apagar", stop).build())
            .build()
    }

    companion object {
        private const val CHANNEL = "car"
        private const val ID = 42
        private const val ACTION_STOP = "com.aurora.CAR_STOP"
        @Volatile var running = false

        fun start(ctx: Context) { ctx.startForegroundService(Intent(ctx, CarVoiceService::class.java)) }
        fun stop(ctx: Context) { ctx.startService(Intent(ctx, CarVoiceService::class.java).setAction(ACTION_STOP)) }
    }
}
