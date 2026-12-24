package com.aurora

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.min

/**
 * Pantalla del modo coche: la esfera grande, una frase y un botón enorme. Se ve también con el teléfono bloqueado y se cierra sola cuando
 * el modo coche se apaga. 0.32: la esfera, la frase y el botón quedan donde los deja la interfaz (aurora.js, carShow), para que al pasar
 * de una pantalla a la otra no se note.
 * 0.33: también es lo que abren el botón de encendido y el de los audífonos: escucha enseguida, contesta y se cierra.
 */
class CarActivity : Activity() {
    private lateinit var orb: AuroraOrb
    private lateinit var frase: TextView
    private lateinit var fin: TextView
    private var dp = 1f
    private var presionado = false    // un botón la abrió y aún no se le pide escuchar: Android presta el micrófono solo con la pantalla a la vista
    private var desdeOtraApp = false  // al terminar se vuelve a lo que estabas haciendo, no a Aurora

    private fun dp(v: Int) = (v * dp).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Palette.follow(this)
        window.paintBars()
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        dp = resources.displayMetrics.density

        orb = AuroraOrb(this)
        frase = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE   // TalkBack anuncia «Lo escucho», «Un momento»…
            setTextColor(Palette.ink); typeface = Typeface.SERIF; gravity = Gravity.CENTER_HORIZONTAL; maxLines = 7
        }
        fin = TextView(this).apply {
            textSize = 23f; setTextColor(Palette.ink); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); gravity = Gravity.CENTER
            background = RippleDrawable(ColorStateList.valueOf(Palette.alpha(Palette.lilac, 90)), GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(Palette.bubble) }, null)
            setOnClickListener { CarVoiceService.stop(this@CarActivity) }
        }
        val raiz = object : FrameLayout(this) {
            /** Los mismos lugares que la interfaz: la esfera al 33 % de alto, la frase al 66 % y el botón abajo. */
            override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
                val lado = min(w * .8f, h * .46f).toInt()
                orb.layoutParams = LayoutParams(lado, lado).apply { leftMargin = (w - lado) / 2; topMargin = (min(h * .33f, 330 * dp) - lado / 2f).toInt() }
                frase.layoutParams = LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = (h * .66f).toInt(); leftMargin = dp(20); rightMargin = dp(20) }
                post { requestLayout() }
            }
        }.apply {
            setBackgroundColor(if (Palette.dark) 0xFF14111F.toInt() else 0xFFFBF8FF.toInt())
            setOnClickListener { CarVoiceService.hush(this@CarActivity) }   // un toque calla a Aurora
            addView(orb); addView(frase)
            addView(fin, FrameLayout.LayoutParams(MATCH_PARENT, dp(96), Gravity.BOTTOM).apply { leftMargin = dp(20); rightMargin = dp(20); bottomMargin = dp(40) })
        }
        setContentView(raiz)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (b == null) llega(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); llega(intent) }

    /** ¿La abrió un botón? Al volver a ella desde «Recientes» llega el mismo pedido, y ahí no se debe escuchar sin que lo pidas. */
    private fun llega(i: Intent?) {
        if (i == null || i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (!i.getBooleanExtra(EXTRA_BOTON, false) && i.action !in BOTONES) return
        presionado = true
        if (!CarVoiceService.activo) desdeOtraApp = !MainActivity.recien()
    }

    /**
     * El modo coche mantiene la pantalla encendida y esconde la barra de gestos; una conversación suelta no: así se apaga en la bolsa y
     * Android no le pone encima su aviso de «pantalla completa».
     */
    private fun acomoda() {
        val coche = CarVoiceService.running || (CarVoiceService.starting && !presionado)
        if (coche) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        fin.text = if (coche) "Apagar" else "Terminar"
        @Suppress("DEPRECATION")
        window.decorView.apply {
            val completa = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            systemUiVisibility = if (coche) systemUiVisibility or completa else systemUiVisibility and completa.inv()
        }
    }

    private fun show(s: CarState) {
        if (s == CarState.STOPPED) { if (!presionado && !CarVoiceService.starting) cierra(); return }
        acomoda()
        orb.state = CarScreen.orb(s)
        orb.contentDescription = if (CarScreen.symbolVisible(s)) "Aurora te está escuchando" else null
        val t = CarScreen.phrase(s, CarBus.live, Conversation.all().lastOrNull { !it.mine }?.text.orEmpty())
        frase.text = t
        frase.textSize = if (t.length > 60) 22f else 38f
    }

    @Suppress("DEPRECATION")
    private fun cierra() { if (desdeOtraApp) moveTaskToBack(true); finish(); overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out) }

    private val delCoche: (CarState) -> Unit = { s -> runOnUiThread { show(s) } }

    override fun onStart() {
        super.onStart()
        visible = true
        CarBus.listener = delCoche
        // el servicio arranca en paralelo: mientras arranca se muestra «Diga Aurora»; si ya falló, se cierra y la app dice por qué
        if (presionado) { show(if (CarVoiceService.activo) CarBus.state else CarState.THINKING); return }
        if (CarBus.state == CarState.STOPPED && !CarVoiceService.starting && !CarVoiceService.activo) {
            android.widget.Toast.makeText(this, CarPrefs.lastError(this).ifBlank { "El modo coche no pudo encender." }, android.widget.Toast.LENGTH_LONG).show()
            cierra()
            return
        }
        show(CarBus.state.takeIf { it != CarState.STOPPED } ?: CarState.WAITING)
    }

    override fun onResume() {
        super.onResume()
        if (!presionado) return
        presionado = false
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            android.widget.Toast.makeText(this, "Abre Aurora y dale permiso al micrófono", android.widget.Toast.LENGTH_LONG).show()
            cierra()
            return
        }
        CarVoiceService.boton(this)
    }

    override fun onStop() {
        visible = false
        if (CarBus.listener === delCoche) CarBus.listener = null
        super.onStop()
    }

    companion object {
        @Volatile var visible = false
        private const val EXTRA_BOTON = "boton"
        /** Lo que manda Android al mantener presionado el botón de unos audífonos, con el teléfono abierto o bloqueado. */
        private val BOTONES = setOf(Intent.ACTION_VOICE_COMMAND, android.speech.RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE)

        /** Abrir escuchando, también encima del bloqueo. */
        fun conBoton(ctx: Context): Intent = Intent(ctx, CarActivity::class.java).putExtra(EXTRA_BOTON, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
