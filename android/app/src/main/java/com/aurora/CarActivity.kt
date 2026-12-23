package com.aurora

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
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
 */
class CarActivity : Activity() {
    private lateinit var orb: AuroraOrb
    private lateinit var frase: TextView
    private var dp = 1f

    private fun dp(v: Int) = (v * dp).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Palette.follow(this)
        window.paintBars()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        dp = resources.displayMetrics.density

        orb = AuroraOrb(this)
        frase = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE   // TalkBack anuncia «Lo escucho», «Un momento»…
            setTextColor(Palette.ink); typeface = Typeface.SERIF; gravity = Gravity.CENTER_HORIZONTAL; maxLines = 7
        }
        val apagar = TextView(this).apply {
            text = "Apagar"; textSize = 23f; setTextColor(Palette.ink); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); gravity = Gravity.CENTER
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
            addView(apagar, FrameLayout.LayoutParams(MATCH_PARENT, dp(96), Gravity.BOTTOM).apply { leftMargin = dp(20); rightMargin = dp(20); bottomMargin = dp(40) })
        }
        setContentView(raiz)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    private fun show(s: CarState) {
        if (s == CarState.STOPPED) { cierra(); return }
        orb.state = CarScreen.orb(s)
        orb.contentDescription = if (CarScreen.symbolVisible(s)) "Aurora te está escuchando" else null
        val t = CarScreen.phrase(s, CarBus.live, Conversation.all().lastOrNull { !it.mine }?.text.orEmpty())
        frase.text = t
        frase.textSize = if (t.length > 60) 22f else 38f
    }

    @Suppress("DEPRECATION")
    private fun cierra() { finish(); overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out) }

    private val delCoche: (CarState) -> Unit = { s -> runOnUiThread { show(s) } }

    override fun onStart() {
        super.onStart()
        visible = true
        CarBus.listener = delCoche
        // el servicio arranca en paralelo: mientras arranca se muestra «Diga Aurora»; si ya falló, se cierra y la app dice por qué
        if (CarBus.state == CarState.STOPPED && !CarVoiceService.starting && !CarVoiceService.running) {
            android.widget.Toast.makeText(this, CarPrefs.lastError(this).ifBlank { "El modo coche no pudo encender." }, android.widget.Toast.LENGTH_LONG).show()
            cierra()
            return
        }
        show(CarBus.state.takeIf { it != CarState.STOPPED } ?: CarState.WAITING)
    }

    override fun onStop() {
        visible = false
        if (CarBus.listener === delCoche) CarBus.listener = null
        super.onStop()
    }

    companion object { @Volatile var visible = false }
}
