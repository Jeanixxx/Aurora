package com.aurora

import android.content.Context
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** El encabezado y el aviso de «vacío» que comparten todas las ventanas. */
object Headline {
    fun make(ctx: Context, ui: Ui, title: String, subtitle: String) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ui.dp(4), ui.dp(4), 0, ui.dp(6))
        addView(TextView(ctx).apply { text = title; textSize = 28f; typeface = ui.serif; setTextColor(Palette.ink) })
        addView(TextView(ctx).apply { text = subtitle; textSize = 13f; setTextColor(Palette.mist) })
    }

    fun empty(ctx: Context, ui: Ui, message: String) = TextView(ctx).apply {
        text = message
        textSize = 15f
        typeface = ui.light
        setTextColor(Palette.mist)
        setLineSpacing(0f, 1.25f)
        setPadding(ui.dp(4), ui.dp(24), ui.dp(4), 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
