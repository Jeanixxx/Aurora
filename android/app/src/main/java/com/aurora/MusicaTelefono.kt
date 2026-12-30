package com.aurora

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.view.KeyEvent
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 0.35: la música en el teléfono de verdad. Qué intentar y qué contestar lo decide [Musica]; aquí se miran los reproductores (el acceso
 * a notificaciones que Aurora ya tiene deja verlos y mandarles, también con la pantalla apagada) y se guarda la bitácora.
 * Todo corre en un hilo propio, de una orden a la vez: la nueva cancela a la que siga intentando.
 */
object MusicaTelefono {
    private val hilo = Executors.newSingleThreadExecutor { r -> Thread(r, "musica").apply { isDaemon = true } }
    private val turno = AtomicInteger()
    private const val PREFS = "aurora"
    private const val ULTIMA = "musica_ultima"
    private const val BITACORA = "musica_bitacora"
    private val HORA = DateTimeFormatter.ofPattern("d/M HH:mm")
    private var bitacora: BitacoraMusica? = null

    /** Aurora detuvo la música para oírte por los audífonos ([FocusAdapter]). */
    @Volatile var enPausa = false
    @Volatile private var arranco = -60_000L

    /** ¿Aurora acaba de poner o cambiar la música? Entonces no se queda escuchando: oiría la canción. */
    fun reciente(): Boolean = SystemClock.elapsedRealtime() - arranco < 30_000

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    @Synchronized fun bitacora(ctx: Context): BitacoraMusica = bitacora ?: BitacoraMusica(prefs(ctx).getString(BITACORA, null)).also { bitacora = it }

    fun acceso(ctx: Context) = Real(ctx.applicationContext) { false }.acceso

    /** Pone [pedido] en una app concreta (nunca un selector). Si no está instalada, lo dice en vez de usar otra. */
    fun pon(ctx: Context, pedido: String, appId: String, listo: (Pair<Boolean, String>) -> Unit) {
        val app = MusicApps.byId(appId)
        when {
            app == null -> listo(false to "app de música desconocida: $appId")
            ctx.packageManager.getLaunchIntentForPackage(app.pkg) == null -> listo(false to "no_instalada")
            else -> corre(ctx, app.label, true, listo) { Musica.pon(it, app, pedido) }
        }
    }

    /** play, pause, next o previous. */
    fun boton(ctx: Context, accion: String, listo: (Pair<Boolean, String>) -> Unit) {
        val ultima = prefs(ctx).getString(ULTIMA, null)
        val nombre = MusicApps.ALL.firstOrNull { it.pkg == (ultima ?: Musica.SPOTIFY) }?.label ?: "otra app"
        corre(ctx, nombre, accion != "pause", listo) { Musica.boton(it, accion, ultima, enPausa) }
    }

    private fun corre(ctx: Context, app: String, pone: Boolean, listo: (Pair<Boolean, String>) -> Unit, f: (ReproductorMusica) -> ResultadoMusica) {
        val c = ctx.applicationContext
        val n = turno.incrementAndGet()
        hilo.execute {
            // con la pantalla apagada el procesador se duerme a media espera
            val despierto = runCatching { c.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aurora:musica").apply { acquire(30_000L) } }.getOrNull()
            val r = try { f(Real(c) { turno.get() != n }) } catch (e: Exception) { ResultadoMusica(false, "la música falló: ${e.message}", listOf("error: ${e.javaClass.simpleName}")) }
            finally { runCatching { if (despierto?.isHeld == true) despierto.release() } }
            if (r.ok && pone) { arranco = SystemClock.elapsedRealtime(); mira(c) }
            val b = bitacora(c)
            b.agrega(BitacoraMusica.Intento(LocalDateTime.now().format(HORA), app, r.pasos, r.ok))
            prefs(c).edit().putString(BITACORA, b.json()).apply()
            listo(r.par)
        }
    }

    /** ¿Hay un reproductor sonando ahora mismo? (no cuenta la voz de Aurora; sin acceso a notificaciones, no). */
    fun suena(ctx: Context): Boolean = Real(ctx.applicationContext) { false }.activo() != null

    /** Recuerda la app de música que está sonando, para «pon música» sin decir cuál. Solo el nombre del paquete. */
    fun mira(ctx: Context) {
        val s = Real(ctx.applicationContext) { false }.activo() ?: return
        val deAudio = runCatching { ctx.packageManager.getApplicationInfo(s.pkg, 0).category == ApplicationInfo.CATEGORY_AUDIO }.getOrDefault(false)
        if (Musica.esDeMusica(s.pkg, deAudio) && prefs(ctx).getString(ULTIMA, null) != s.pkg) prefs(ctx).edit().putString(ULTIMA, s.pkg).apply()
    }

    private class Real(private val ctx: Context, private val basta: () -> Boolean) : ReproductorMusica {
        private val msm = ctx.getSystemService(MediaSessionManager::class.java)
        private val am = ctx.getSystemService(AudioManager::class.java)

        /** Los reproductores vivos, o null si falta el acceso a notificaciones. */
        private fun sesiones(): List<MediaController>? =
            runCatching { msm.getActiveSessions(ComponentName(ctx, AuroraListener::class.java)).filter { it.packageName != ctx.packageName } }.getOrNull()
        private fun sesion(pkg: String): MediaController? = sesiones()?.filter { it.packageName == pkg }?.let { l -> l.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: l.firstOrNull() }

        override val acceso by lazy { sesiones() != null }

        private fun ve(c: MediaController): Sonido {
            val st = c.playbackState
            val md = c.metadata
            fun texto(vararg k: String) = k.firstNotNullOfOrNull { md?.getText(it)?.toString()?.takeIf { t -> t.isNotBlank() } }.orEmpty()
            val suena = st?.state == PlaybackState.STATE_PLAYING
            // la posición viene de la última vez que la app avisó: si suena, ha seguido corriendo
            val pos = st?.position?.takeIf { it >= 0 }?.let { p -> if (suena) p + ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong() else p } ?: -1
            return Sonido(c.packageName, suena, texto(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
                texto(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE), pos,
                carga = st?.state == PlaybackState.STATE_BUFFERING || st?.state == PlaybackState.STATE_CONNECTING,
                busca = (st?.actions ?: 0L) and PlaybackState.ACTION_PLAY_FROM_SEARCH != 0L)
        }

        override fun de(pkg: String): Sonido? = sesion(pkg)?.let(::ve)
        override fun activo(): Sonido? = sesiones()?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }?.let(::ve)
        override fun suenaAlgo(): Boolean = am.isMusicActive && !AuroraVoice.speaking   // la voz de Aurora también cuenta como música para Android

        override fun buscar(pkg: String, pedido: String): Boolean = runCatching {
            sesion(pkg)!!.transportControls.playFromSearch(pedido, Bundle().apply {
                putString(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*"); putString(SearchManager.QUERY, pedido)
            })
        }.isSuccess

        override fun abrir(app: MusicApps.App, pedido: String): ReproductorMusica.Abrio {
            if (!PhoneActions.canLaunch(ctx)) return ReproductorMusica.Abrio.SIN_PERMISO
            val busqueda = when {
                pedido.isBlank() -> null
                app.kind == MusicApps.Kind.YOUTUBE -> Intent(Intent.ACTION_SEARCH).putExtra("query", pedido)
                else -> Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                    .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*").putExtra(SearchManager.QUERY, pedido)
            }
            if (busqueda != null && runCatching { ctx.startActivity(busqueda.setPackage(app.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return ReproductorMusica.Abrio.SI
            // respaldo: abrir la misma app aunque no acepte la búsqueda directa
            return if (runCatching { ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(app.pkg)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) ReproductorMusica.Abrio.FALLO
            else if (busqueda == null) ReproductorMusica.Abrio.SI else ReproductorMusica.Abrio.SIN_BUSQUEDA
        }

        override fun boton(pkg: String?, accion: String): Boolean {
            val c = pkg?.let { sesion(it) }
            if (c != null) return runCatching {
                c.transportControls.run { when (accion) { "play" -> play(); "pause" -> pause(); "next" -> skipToNext(); else -> skipToPrevious() } }
            }.isSuccess
            val tecla = when (accion) { "play" -> KeyEvent.KEYCODE_MEDIA_PLAY; "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE; "next" -> KeyEvent.KEYCODE_MEDIA_NEXT; else -> KeyEvent.KEYCODE_MEDIA_PREVIOUS }
            if (pkg != null) {
                // sin sesión viva: el botón de unos audífonos, dirigido a esa app para que despierte
                val quien = ctx.packageManager.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(pkg), 0).firstOrNull()?.activityInfo
                val mandado = quien != null && runCatching {
                    for (a in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) ctx.sendOrderedBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON)
                        .setComponent(ComponentName(quien.packageName, quien.name)).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(a, tecla)), null)
                }.isSuccess
                if (accion != "play") return mandado
                if (runCatching { ctx.packageManager.getApplicationInfo(pkg, 0) }.isFailure) return false
                if (mandado) { espera(1_200); if (cancelada() || sesion(pkg) != null || (!acceso && suenaAlgo())) return true }
            }
            // la tecla de siempre: Android se la da al último reproductor que sonó
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, tecla))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, tecla))
            return true
        }

        override fun espera(ms: Long) = Thread.sleep(ms)
        override fun cancelada() = basta()
    }
}
