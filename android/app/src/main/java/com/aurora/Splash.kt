package com.aurora

import android.animation.ValueAnimator
import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** La entrada: el logo de Aurora, quieto y elegante, y abajo, pequeño, el nombre del entorno. Se va solo o al tocar. */
class Splash(ctx: Context, ui: Ui) {
    private val orb = AuroraOrb(ctx).apply { layoutParams = LinearLayout.LayoutParams(ui.dp(170), ui.dp(170)) }
    val view = FrameLayout(ctx).apply {
        setBackgroundColor(Palette.paper)
        isClickable = true   // tapa lo de abajo mientras dura
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(orb)
            addView(TextView(ctx).apply {
                text = "Aurora"
                textSize = 44f
                typeface = ui.light
                letterSpacing = 0.14f
                setTextColor(Palette.ink)
                setPadding(0, ui.dp(18), 0, 0)
            })
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(TextView(ctx).apply {
            text = "Jean Environment"
            textSize = 19f
            typeface = ui.light
            letterSpacing = 0.22f
            gravity = Gravity.CENTER
            setTextColor(Palette.ink)
            alpha = 0.72f
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { bottomMargin = ui.dp(44) })
        contentDescription = "Aurora, Jean Environment"
    }

    /** Se pone encima de [root], entra suave, se queda un instante y se retira. */
    fun play(root: FrameLayout) {
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val leave = { if (view.parent != null) view.animate().alpha(0f).setDuration(520).withEndAction { root.removeView(view) }.start() }
        view.setOnClickListener { leave() }
        if (!ValueAnimator.areAnimatorsEnabled()) { view.postDelayed({ leave() }, 700); return }
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(520).start()
        view.postDelayed({ leave() }, 1900)
    }
}
