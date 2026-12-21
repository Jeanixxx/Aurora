package com.aurora

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * La entrada, en tres tiempos sobre un cielo de aurora boreal:
 * 1) «Jean Environment» en grande; 2) se eleva y aparece la esfera con «Aurora Assistant»; 3) se abre la app.
 * Tocar la pantalla la salta. Con las animaciones del sistema apagadas, solo se muestra un instante.
 */
class Splash(private val ctx: Context, private val ui: Ui) {
    private val night = 0xFF0B0814.toInt()
    private val inkNight = 0xFFF3EEFF.toInt()

    private fun glow(color: Int, size: Int, x: Int, y: Int) = View(ctx).apply {
        background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = ui.dp(size / 2).toFloat()
            setColors(intArrayOf(Palette.alpha(color, 150), Palette.alpha(color, 0)))
        }
        layoutParams = FrameLayout.LayoutParams(ui.dp(size), ui.dp(size)).apply { leftMargin = ui.dp(x); topMargin = ui.dp(y) }
    }

    private val lights = listOf(glow(Palette.mint, 420, -140, 40), glow(Palette.lilac, 440, 90, 220), glow(Palette.rose, 360, -60, 480))

    // 0.26: el logo de «Jean Environment» más grande (72 y 36, antes 58 y 30); en dp para que el tamaño de letra no lo desborde
    private val jean = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(TextView(ctx).apply {
            text = "Jean"; setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 72f); typeface = ui.serif; gravity = Gravity.CENTER; setTextColor(inkNight); letterSpacing = 0.02f
        })
        addView(TextView(ctx).apply {
            text = "Environment"; setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 36f); maxLines = 1; typeface = ui.light; gravity = Gravity.CENTER; setTextColor(inkNight); letterSpacing = 0.18f
        })
    }

    private val orb = AuroraOrb(ctx).apply { layoutParams = LinearLayout.LayoutParams(ui.dp(150), ui.dp(150)) }
    private val assistant = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        alpha = 0f
        addView(orb)
        addView(TextView(ctx).apply {
            text = "Aurora"; textSize = 40f; typeface = ui.light; gravity = Gravity.CENTER; setTextColor(inkNight); letterSpacing = 0.12f
            setPadding(0, ui.dp(16), 0, 0)
        })
        addView(TextView(ctx).apply {
            text = "Assistant"; textSize = 16f; typeface = ui.medium; gravity = Gravity.CENTER; setTextColor(Palette.mint); letterSpacing = 0.32f
        })
    }

    val view = FrameLayout(ctx).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(night, 0xFF161029.toInt(), 0xFF1E1236.toInt()))
        isClickable = true   // tapa lo de abajo mientras dura
        lights.forEach { addView(it) }
        val full = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        addView(jean, FrameLayout.LayoutParams(full))
        addView(assistant, FrameLayout.LayoutParams(full))
        contentDescription = "Jean Environment. Aurora Assistant"
    }

    /** Se pone encima de [root] y se retira sola al terminar. */
    fun play(root: FrameLayout) {
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        var gone = false
        val leave = {
            if (!gone && view.parent != null) {
                gone = true
                view.animate().alpha(0f).setDuration(480).withEndAction { root.removeView(view) }.start()
            }
        }
        view.setOnClickListener { leave() }
        if (!ValueAnimator.areAnimatorsEnabled()) {
            jean.alpha = 0f; assistant.alpha = 1f
            view.postDelayed({ leave() }, 900); return
        }
        // 0.24.1: la entrada completa (unos 4 s) solo la primera vez del día; las demás, la esfera y «Aurora» un momento
        val prefs = ctx.getSharedPreferences("aurora", Context.MODE_PRIVATE)
        val today = java.time.LocalDate.now().toString()
        if (prefs.getString("splash_day", "") == today) {
            jean.alpha = 0f
            assistant.alpha = 0f; assistant.scaleX = .96f; assistant.scaleY = .96f
            assistant.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(Motion.ease).start()
            view.postDelayed({ leave() }, 900)
            return
        }
        prefs.edit().putString("splash_day", today).apply()
        Haptics.play(ctx, Haptics.Kind.TAP)
        // las luces se mueven despacio, como una aurora de verdad
        lights.forEachIndexed { i, l ->
            l.animate().translationX(ui.dp(if (i % 2 == 0) 50 else -50).toFloat()).translationY(ui.dp(if (i == 1) -30 else 30).toFloat())
                .setDuration(3600).start()
        }
        // 1) Jean Environment, grande
        jean.alpha = 0f; jean.scaleX = 0.92f; jean.scaleY = 0.92f
        jean.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(700).setInterpolator(DecelerateInterpolator()).start()
        // 2) sube y se desvanece; entra Aurora Assistant con la esfera
        view.postDelayed({
            jean.animate().alpha(0f).translationY(-ui.dp(60).toFloat()).setDuration(520).start()
            assistant.translationY = ui.dp(30).toFloat()
            assistant.animate().alpha(1f).translationY(0f).setStartDelay(260).setDuration(620).setInterpolator(DecelerateInterpolator()).start()
            orb.state = OrbState.SPEAKING
        }, 1500)
        // 3) a la app
        view.postDelayed({ orb.state = OrbState.IDLE; leave() }, 3500)
    }
}
