package com.aurora

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Pantalla del modo coche: fondo oscuro, el estado en una línea y, solo mientras Aurora te escucha,
 * la aurora en grande. Se cierra sola cuando el modo coche se apaga.
 */
class CarActivity : Activity() {
    private lateinit var orb: AuroraOrb
    private lateinit var status: TextView
    private lateinit var reply: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Palette.follow(this)
        window.paintBars()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        orb = AuroraOrb(this).apply { alpha = 0f; layoutParams = LinearLayout.LayoutParams(dp(300), dp(300)) }
        status = TextView(this).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE // TalkBack anuncia «Te escucho», «Pensando…»
            textSize = 26f; setTextColor(Palette.ink); typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        reply = TextView(this).apply {
            textSize = 17f; setTextColor(Palette.mist); gravity = Gravity.CENTER
            setPadding(dp(28), dp(16), dp(28), 0); maxLines = 6
        }
        val stop = TextView(this).apply {
            text = "Apagar modo coche"; textSize = 16f; setTextColor(Palette.badText); gravity = Gravity.CENTER
            setPadding(dp(24), dp(16), dp(24), dp(16))
            setOnClickListener { CarVoiceService.stop(this@CarActivity) }
        }
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(orb); addView(status); addView(reply)
        }
        setContentView(FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Palette.paper, Palette.dawn))
            setOnClickListener { CarVoiceService.hush(this@CarActivity) } // un toque calla a Aurora
            addView(center, FrameLayout.LayoutParams(-1, -1))
            addView(stop, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(24) })
        })
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or (if (Palette.dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
    }

    private fun show(s: CarState) {
        if (s == CarState.STOPPED) { finish(); return }
        status.text = CarScreen.label(s)
        orb.state = CarScreen.orb(s)
        orb.contentDescription = if (CarScreen.symbolVisible(s)) "Aurora te está escuchando" else null
        orb.animate().alpha(if (CarScreen.symbolVisible(s)) 1f else 0f).setDuration(280).start()
        val last = Conversation.all().lastOrNull { !it.mine }
        val live = CarBus.live
        reply.text = when {
            s == CarState.SPEAKING && live.isNotEmpty() -> live   // la respuesta en curso, no la anterior
            s == CarState.SPEAKING || s == CarState.WAITING -> last?.text.orEmpty()
            else -> ""
        }
    }

    override fun onStart() {
        super.onStart()
        visible = true
        CarBus.listener = { s -> runOnUiThread { show(s) } }
        // el servicio arranca en paralelo: mientras arranca se muestra «Di Aurora»; si ya falló, se dice por qué y se cierra
        if (CarBus.state == CarState.STOPPED && !CarVoiceService.starting && !CarVoiceService.running) {
            val why = CarPrefs.lastError(this).ifBlank { "El modo coche no pudo encender." }
            android.widget.Toast.makeText(this, why, android.widget.Toast.LENGTH_LONG).show()
            finish()
            return
        }
        show(CarBus.state.takeIf { it != CarState.STOPPED } ?: CarState.WAITING)
    }

    override fun onStop() {
        visible = false
        CarBus.listener = null
        super.onStop()
    }

    companion object { @Volatile var visible = false }
}
