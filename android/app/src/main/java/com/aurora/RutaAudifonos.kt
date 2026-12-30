package com.aurora

import android.annotation.TargetApi
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * 0.33: oír por el micrófono de los audífonos Bluetooth, como en una llamada. Se abre solo mientras te escucha y se cierra antes de
 * contestar, porque con Bluetooth clásico el micrófono y el sonido bueno no caben a la vez. Qué conviene en cada caso lo decide
 * [Audifonos]; aquí solo se le pide a Android. Antes de Android 12, o si los audífonos no contestan, se oye con el teléfono.
 *
 * [seFueron]: se desconectaron, o los apretaste para «colgar», mientras se hablaba con ellos.
 */
class RutaAudifonos(ctx: Context, private val seFueron: () -> Unit) : RutaMic {
    private val am = ctx.getSystemService(AudioManager::class.java)
    private val espera = Handler(Looper.getMainLooper())
    private var listo: (() -> Unit)? = null
    private var apaga: (() -> Unit)? = null      // deshace lo que se le pidió a Android
    private var conAudifonos = false             // esta conversación empezó con audífonos puestos

    /** El micrófono de los audífonos ya está abierto: el tono debe sonar por ese canal o no se oiría. */
    @Volatile var enLlamada = false
        private set
    @Volatile private var cerrado = 0L

    /** Milisegundos que hay que esperar antes de hablar, mientras los audífonos vuelven al sonido bueno. */
    fun falta(): Long = Audifonos.falta(SystemClock.elapsedRealtime(), cerrado)

    /** ¿Se va a oír por los audífonos? Entonces la música se pausa en vez de solo bajar: no cabría de todos modos. */
    fun disponible(): Boolean = Build.VERSION.SDK_INT >= 31 && conMicrofono() != null

    private val conectados = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(quitados: Array<out AudioDeviceInfo>) {
            // se confirma un instante después: al cambiar de música a llamada Android puede quitarlos y volverlos a poner
            if (Audifonos.hay(quitados.map { it.type })) espera.postDelayed({ if (conAudifonos && !hay()) pierde() }, 600)
        }
    }

    init { am.registerAudioDeviceCallback(conectados, espera) }

    /** ¿Hay audífonos Bluetooth puestos? */
    fun hay() = Audifonos.hay(am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type })

    @TargetApi(31)
    private fun conMicrofono(): AudioDeviceInfo? {
        val l = am.availableCommunicationDevices
        val tipo = Audifonos.conMicrofono(l.map { it.type }) ?: return null
        return l.firstOrNull { it.type == tipo }
    }

    @Synchronized override fun abre(listo: () -> Unit) {
        conAudifonos = hay()
        if (Build.VERSION.SDK_INT < 31) { listo(); return }
        val d = conMicrofono()
        if (d == null) { listo(); return }
        suelta()
        this.listo = listo
        pide(d)
        espera.postDelayed(tarda, ESPERA_MAX)
    }

    @TargetApi(31)
    private fun pide(d: AudioDeviceInfo) {
        // Android avisa con ese aparato solo cuando el canal quedó abierto de verdad; con otro, si se cerró
        val oye = AudioManager.OnCommunicationDeviceChangedListener { a -> if (a?.id == d.id) entrega(true) else if (enLlamada) pierde() }
        am.addOnCommunicationDeviceChangedListener({ espera.post(it) }, oye)
        val silencio = runCatching { silencio() }.getOrNull()
        apaga = {
            am.removeOnCommunicationDeviceChangedListener(oye)
            am.clearCommunicationDevice()
            silencio?.let { t -> runCatching { t.stop() }; t.release() }
        }
        if (!runCatching { am.setCommunicationDevice(d) }.getOrDefault(false)) { suelta(); entrega(false); return }
        if (am.communicationDevice?.id == d.id) espera.post { entrega(true) }   // ya estaba abierto
    }

    /** Android le quita los audífonos a los pocos segundos a la app que no suena ni graba, y aquí graba Google: suena un silencio. */
    private fun silencio(): AudioTrack {
        val muestras = ShortArray(HZ)   // un segundo de ceros, en vuelta
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(HZ).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(muestras.size * 2)
            .build().apply { write(muestras, 0, muestras.size); setLoopPoints(0, muestras.size, -1); play() }
    }

    private val tarda = Runnable { entrega(false) }   // no contestaron: se oye con el teléfono, que siempre está

    private fun entrega(porAudifonos: Boolean) {
        val l = synchronized(this) {
            espera.removeCallbacks(tarda)
            val l = listo ?: return
            listo = null
            if (porAudifonos) enLlamada = true else suelta()
            l
        }
        l()
    }

    private fun pierde() {
        synchronized(this) { if (!conAudifonos) return; conAudifonos = false }
        seFueron()
    }

    @Synchronized override fun cierra() {
        espera.removeCallbacks(tarda)
        listo = null
        suelta()
    }

    private fun suelta() {
        val a = apaga ?: return
        apaga = null
        if (enLlamada) cerrado = SystemClock.elapsedRealtime()
        enLlamada = false
        a()
    }

    /** Se acabó el servicio. */
    fun termina() { cierra(); am.unregisterAudioDeviceCallback(conectados); espera.removeCallbacksAndMessages(null) }

    companion object {
        private const val ESPERA_MAX = 2500L
        private const val HZ = 16000

        /** Lo que manda Android cuando mantienes presionado el botón de los audífonos. */
        fun orden() = Intent(Intent.ACTION_VOICE_COMMAND)

        /** El paquete que hoy abriría ese botón («android» si hay varias y preguntaría cuál). */
        fun quienAtiende(ctx: Context): String? =
            ctx.packageManager.resolveActivity(orden(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName

        /** Para la fila «Audífonos» del panel. */
        fun estado(ctx: Context): Pair<String, String> {
            val d = ctx.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { Audifonos.hay(listOf(it.type)) }
            val nombre = d?.let { it.productName?.toString()?.takeIf { n -> n.isNotBlank() } ?: "Audífonos" }
            return Audifonos.fila(nombre, Audifonos.dueno(quienAtiende(ctx), ctx.packageName))
        }
    }
}
