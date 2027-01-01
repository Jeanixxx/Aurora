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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/**
 * Modo coche: servicio en primer plano con micrófono. Espera la palabra "Aurora" y atiende un turno de voz
 * manos libres. Si Android lo detiene, no se reinicia solo (lo indica la notificación y el panel de la app).
 * 0.33: también atiende una sola conversación cuando presionas el botón de encendido o el de los audífonos ([boton]); al terminar se apaga.
 */
class CarVoiceService : Service() {
    private var session: CarSession? = null
    private var ruta: RutaAudifonos? = null
    private var ultimo = 0   // el último pedido recibido: si llega otro mientras se apaga, Android no lo pierde
    private val main = Handler(Looper.getMainLooper())
    private val despierto = mutableListOf<PowerManager.WakeLock>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ultimo = startId
        if (intent?.action == ACTION_STOP) { shutdown(); return START_NOT_STICKY }
        if (intent?.action == ACTION_HUSH) { session?.hush(); return START_NOT_STICKY }
        if (intent?.action == ACTION_BOTON) { presionado(); return START_NOT_STICKY }
        if (running) { starting = false; return START_NOT_STICKY }
        HubClient.load(this)
        startForegroundCompat(note("Di «Aurora»", chip(CarState.WAITING))) // Android exige entrar en primer plano de inmediato
        val missing = CarPrefs.missing(this)
        if (missing != null) {
            CarPrefs.setLastError(this, missing)
            starting = false
            if (session != null) return START_NOT_STICKY   // la conversación del botón sigue; solo no se queda esperando la palabra
            CarBus.publish(CarState.STOPPED)   // la pantalla del coche se cierra en vez de decir «Di Aurora» sin escuchar
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(ultimo)
            return START_NOT_STICKY
        }
        CarPrefs.setLastError(this, "")
        val s = session ?: nueva()
        running = true
        porBoton = false
        sueltaDespierto()
        s.start()
        starting = false
        if (CarPrefs.briefing(this)) Briefing.fetch { text -> if (text != null) s.greet(text) }
        return START_NOT_STICKY
    }

    private fun nueva(): CarSession {
        val r = RutaAudifonos(this) { session?.sinAudifonos() }
        val palabra = object : WakeEngine {   // el detector pesa: con el botón ni se crea
            private var real: WakeEngine? = null
            override fun start(onWake: () -> Unit) {
                val w = real ?: WakeEngines.create(this@CarVoiceService) { problem -> CarPrefs.setLastError(this@CarVoiceService, problem); shutdown() }.also { real = it }
                w.start(onWake)
            }
            override fun stop() { real?.stop() }
        }
        ruta = r
        return CarSession(palabra, AndroidSpeech(this), HubAdapter(applicationContext), TtsSpeaker(this, r::falta), FocusAdapter(this, r::disponible), ToneCue(this, r::falta) { r.enLlamada }, r, { sigue(r.hay()) }) { state -> update(state) }
            .also { session = it }
    }

    /** 0.35: cuánto se queda escuchando después de contestar. Con música en la bocina del teléfono, o recién puesta, no: oiría la canción. */
    private fun sigue(audifonos: Boolean) =
        Seguir.ms(CarPrefs.seguir(this), running, audifonos, MusicaTelefono.reciente() || (!running && !audifonos && MusicaTelefono.suena(this)))

    /** 0.33: el botón de encendido o el de los audífonos. Si el modo coche está encendido, solo ahorra decir la palabra. */
    private fun presionado() {
        starting = false
        HubClient.load(this)
        val nuevaConversacion = session == null
        if (nuevaConversacion) {
            // sin permiso de micrófono, o si Android ya no ve la pantalla de Aurora, no deja escuchar: se dice en vez de fallar
            val falla = runCatching { startForegroundCompat(note("Te escucho…", chip(CarState.LISTENING), true)) }.exceptionOrNull()
            if (falla != null) {
                android.widget.Toast.makeText(this, "Android no me dejó abrir el micrófono", android.widget.Toast.LENGTH_LONG).show()
                CarBus.publish(CarState.STOPPED)
                stopSelf(ultimo)
                return
            }
            porBoton = true
            AuroraVoice.stop()   // si estaba leyendo algo, calla para oírte
            mantenDespierto()
        }
        (session ?: nueva()).press()
    }

    /**
     * La conversación del botón suele ser con el teléfono en la bolsa: que no se duerma a media respuesta y, si algo tapa el sensor
     * de cercanía, que apague la pantalla como en una llamada (menos batería y sin toques por accidente).
     */
    private fun mantenDespierto() {
        val pm = getSystemService(PowerManager::class.java)
        for (nivel in listOf(PowerManager.PARTIAL_WAKE_LOCK, PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            if (!pm.isWakeLockLevelSupported(nivel)) continue
            runCatching { pm.newWakeLock(nivel, "aurora:boton").apply { setReferenceCounted(false); acquire(5 * 60_000L) } }.getOrNull()?.let { despierto += it }
        }
    }

    private fun sueltaDespierto() { despierto.forEach { runCatching { if (it.isHeld) it.release() } }; despierto.clear() }

    private fun update(state: CarState) {
        CarBus.publish(state)
        val text = when (state) {
            CarState.WAITING -> "Di «Aurora»"
            CarState.LISTENING -> "Te escucho…"
            CarState.THINKING -> "Pensando…"
            CarState.SPEAKING -> "Hablando…"
            CarState.STOPPED -> {   // terminó la conversación del botón; si lo presionaste otra vez mientras tanto, sigue
                main.post { if (session?.state == CarState.STOPPED) shutdown() }
                return
            }
        }
        getSystemService(NotificationManager::class.java).notify(ID, note(text, chip(state), porBoton))
    }

    private fun shutdown() {
        val s = session
        session = null
        s?.stop()
        ruta?.termina()
        ruta = null
        sueltaDespierto()
        VoskWake.release()
        running = false
        porBoton = false
        starting = false
        CarBus.publish(CarState.STOPPED)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(ultimo)
    }

    override fun onDestroy() {
        if (session != null) shutdown()
        running = false
        porBoton = false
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

    private fun note(text: String, chip: String?, boton: Boolean = false): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Modo coche", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, CarVoiceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(this, 1, Intent(this, CarActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(this, CHANNEL)
            .setContentTitle(if (boton) "Aurora" else "Aurora, modo coche")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, if (boton) "Terminar" else "Apagar", stop).build())
        return LiveUpdate.request(builder, chip).build()
    }

    companion object {
        private const val CHANNEL = "car"
        private const val ID = 42
        private const val ACTION_STOP = "com.aurora.CAR_STOP"
        private const val ACTION_HUSH = "com.aurora.CAR_HUSH"
        private const val ACTION_BOTON = "com.aurora.CAR_BOTON"
        /** El modo coche está encendido, esperando la palabra o conversando. */
        @Volatile var running = false
        /** 0.33: hay una conversación que empezó con un botón, sin modo coche. */
        @Volatile var porBoton = false
        /** Alguien está usando el micrófono desde aquí. */
        val activo get() = running || porBoton
        /** Se pidió encender y el servicio aún no dice si arrancó o falló. */
        @Volatile var starting = false

        fun start(ctx: Context) { starting = true; ctx.startForegroundService(Intent(ctx, CarVoiceService::class.java)) }
        /** 0.33: se presionó un botón. Se llama con la pantalla de Aurora a la vista: solo así Android presta el micrófono. */
        fun boton(ctx: Context) { starting = true; ctx.startService(Intent(ctx, CarVoiceService::class.java).setAction(ACTION_BOTON)) }
        fun hush(ctx: Context) { if (activo) ctx.startService(Intent(ctx, CarVoiceService::class.java).setAction(ACTION_HUSH)) }
        fun stop(ctx: Context) { ctx.startService(Intent(ctx, CarVoiceService::class.java).setAction(ACTION_STOP)) }
    }
}
