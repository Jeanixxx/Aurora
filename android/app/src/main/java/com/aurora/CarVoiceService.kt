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

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { shutdown(); return START_NOT_STICKY }
        if (intent?.action == ACTION_HUSH) { session?.hush(); return START_NOT_STICKY }
        if (session != null) { starting = false; return START_NOT_STICKY }
        HubClient.load(this)
        startForegroundCompat(note("Di «Aurora»", chip(CarState.WAITING))) // Android exige entrar en primer plano de inmediato
        val missing = CarPrefs.missing(this)
        if (missing != null) {
            CarPrefs.setLastError(this, missing)
            starting = false
            CarBus.publish(CarState.STOPPED)   // la pantalla del coche se cierra en vez de decir «Di Aurora» sin escuchar
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        CarPrefs.setLastError(this, "")
        val s = CarSession(
            WakeEngines.create(this) { problem ->
                CarPrefs.setLastError(this, problem)
                shutdown()
            },
            AndroidSpeech(this), HubAdapter(), TtsSpeaker(this), FocusAdapter(this), ToneCue(),
        ) { state -> update(state) }
        session = s
        running = true
        s.start()
        starting = false
        if (CarPrefs.briefing(this)) Briefing.fetch { text -> if (text != null) s.greet(text) }
        return START_NOT_STICKY
    }

    private fun update(state: CarState) {
        CarBus.publish(state)
        val text = when (state) {
            CarState.WAITING -> "Di «Aurora»"
            CarState.LISTENING -> "Te escucho…"
            CarState.THINKING -> "Pensando…"
            CarState.SPEAKING -> "Hablando…"
            CarState.STOPPED -> return
        }
        getSystemService(NotificationManager::class.java).notify(ID, note(text, chip(state)))
    }

    private fun shutdown() {
        session?.stop()
        session = null
        VoskWake.release()
        running = false
        starting = false
        CarBus.publish(CarState.STOPPED)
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

    /** 0.25: lo que dice el chip de la barra de estado (Live Update); corto para que quepa completo. */
    private fun chip(state: CarState) = when (state) {
        CarState.WAITING -> "Aurora"
        CarState.LISTENING -> "Oigo"
        CarState.THINKING -> "Pienso"
        CarState.SPEAKING -> "Habla"
        CarState.STOPPED -> null
    }

    private fun note(text: String, chip: String?): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Modo coche", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, CarVoiceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(this, 1, Intent(this, CarActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(this, CHANNEL)
            .setContentTitle("Aurora, modo coche")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Apagar", stop).build())
        return LiveUpdate.request(builder, chip).build()
    }

    companion object {
        private const val CHANNEL = "car"
        private const val ID = 42
        private const val ACTION_STOP = "com.aurora.CAR_STOP"
        private const val ACTION_HUSH = "com.aurora.CAR_HUSH"
        @Volatile var running = false
        /** Se pidió encender y el servicio aún no dice si arrancó o falló. */
        @Volatile var starting = false

        fun start(ctx: Context) { starting = true; ctx.startForegroundService(Intent(ctx, CarVoiceService::class.java)) }
        fun hush(ctx: Context) { if (running) ctx.startService(Intent(ctx, CarVoiceService::class.java).setAction(ACTION_HUSH)) }
        fun stop(ctx: Context) { ctx.startService(Intent(ctx, CarVoiceService::class.java).setAction(ACTION_STOP)) }
    }
}
