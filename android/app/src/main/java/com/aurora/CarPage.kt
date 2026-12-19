package com.aurora

import android.app.Activity
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** El modo coche en grande: una esfera viva y un botón enorme para encenderlo o apagarlo con una mano. */
class CarPage(private val act: Activity, private val ui: Ui, private val onToggle: () -> Unit) {
    private val orb = AuroraOrb(act).apply {
        layoutParams = LinearLayout.LayoutParams(ui.dp(260), ui.dp(260))
        contentDescription = "Modo coche"
        setOnClickListener { onToggle() }
    }
    private val status = TextView(act).apply { textSize = 18f; typeface = ui.light; gravity = Gravity.CENTER; setTextColor(Palette.mist) }
    private val hint = TextView(act).apply { textSize = 13f; gravity = Gravity.CENTER; setTextColor(Palette.warnText); setPadding(ui.dp(8), ui.dp(10), ui.dp(8), 0) }
    private val button = TextView(act).apply {
        textSize = 22f
        typeface = ui.medium
        gravity = Gravity.CENTER
        minimumHeight = ui.dp(88)
        setOnClickListener { onToggle() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(28) }
    }
    val view = ScrollView(act).apply {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(24))
            addView(orb)
            addView(TextView(act).apply { text = "Modo coche"; textSize = 32f; typeface = ui.serif; gravity = Gravity.CENTER; setTextColor(Palette.ink) })
            addView(status)
            addView(button)
            addView(hint)
        })
    }

    init { render(false) }

    /** La esfera se pausa fuera de pantalla; al asomarse esta ventana, vuelve a moverse. */
    fun wake() = orb.wake()

    fun render(on: Boolean) {
        orb.state = if (on) OrbState.LISTENING else OrbState.IDLE
        status.text = if (on) "Encendido. Di «Aurora» cuando quieras." else "Apagado"
        button.text = if (on) "Apagar modo coche" else "Encender modo coche"
        button.setTextColor(if (on) Palette.ink else Palette.onInk)
        button.background = if (on) ui.fill(Palette.alpha(Palette.rose, 150), 32, Palette.rose) else ui.fill(Palette.ink, 32)
        button.contentDescription = button.text
        // lo que falta para encenderlo (palabra de activación, clave…) se dice aquí mismo, donde se tocó
        hint.text = if (on) "" else CarPrefs.lastError(act).ifEmpty { CarPrefs.missing(act) ?: "" }
    }
}
