package com.aurora

import android.animation.LayoutTransition
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** La barra de abajo: escribir, hablar y enviar. Al escuchar, el campo de texto se cambia por las barras de voz. */
class Composer(ctx: Context, private val ui: Ui, private val onSend: (String) -> Unit, private val onMic: () -> Unit) {
    private val input = EditText(ctx).apply {
        hint = "Escríbele a Aurora"
        setTextColor(Palette.ink)
        setHintTextColor(Palette.mist)
        textSize = 16f
        background = null
        maxLines = 4
        // 0.29: la tecla Enter del teclado dice «Enviar» y envía (antes hacía un renglón nuevo y había que alcanzar la flecha);
        // el texto largo se sigue viendo en varias líneas
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        imeOptions = EditorInfo.IME_ACTION_SEND
        setHorizontallyScrolling(false)
        setOnEditorActionListener { _, action, ev ->
            val enter = ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN
            if (action == EditorInfo.IME_ACTION_SEND || enter) { send(); true } else false
        }
        setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(10))
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }
    private val partial = TextView(ctx).apply {
        textSize = 14f
        setTextColor(Palette.mist)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.START
        setPadding(ui.dp(8), 0, ui.dp(8), 0)
    }
    private val wave = VoiceWave(ctx).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(26)) }
    private val listenBox = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        addView(partial)
        addView(wave)
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }
    private val mic = GlyphView(ctx).apply {
        glyph = Glyph.MIC
        tint = Palette.ink
        contentDescription = "Hablar"
        setPadding(ui.dp(13), ui.dp(13), ui.dp(13), ui.dp(13))
        background = ui.fill(Palette.bubble, 24)
        layoutParams = LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)).apply { rightMargin = ui.dp(6) }
        setOnClickListener { onMic() }
    }
    private val sendGlyph = GlyphView(ctx).apply {
        glyph = Glyph.SEND
        tint = Palette.onAccent   // 0.24.1: tinta oscura sobre lila y rosa, como el «+» (el blanco no llegaba a 3:1)
        setPadding(ui.dp(13), ui.dp(13), ui.dp(13), ui.dp(13))
        layoutParams = FrameLayout.LayoutParams(ui.dp(48), ui.dp(48))
    }
    private val sendBtn = FrameLayout(ctx).apply {
        contentDescription = "Enviar"
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Palette.lilac, Palette.rose)).apply { shape = GradientDrawable.OVAL }
        layoutParams = LinearLayout.LayoutParams(ui.dp(48), ui.dp(48))
        addView(sendGlyph)
        setOnClickListener { send() }
    }

    val view = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ui.dp(14), ui.dp(6), ui.dp(6), ui.dp(6))
        background = ui.card(30)
        ui.lift(this)
        layoutTransition = LayoutTransition().apply {
            enableTransitionType(LayoutTransition.CHANGING)
            setDuration(200)
        }
        addView(input)
        addView(listenBox)
        addView(mic)
        addView(sendBtn)
    }

    private fun send() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
        pulseSend()
        onSend(text)
    }

    /** ¿Estás escribiendo algo? Entonces Aurora no te cambia de ventana. */
    fun hasDraft() = input.text.isNotBlank()

    /** Pone un comienzo de frase en el campo y deja el cursor al final para que sigas escribiendo. */
    fun prefill(text: String) {
        input.setText(text)
        input.setSelection(text.length)
        input.requestFocus()
    }

    /** 0.29: listo para escribir (atajo «Escríbele»): el cursor en el campo y el teclado arriba. */
    fun focusAndType() {
        input.requestFocus()
        input.post {
            (input.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun setListening(on: Boolean) {
        input.visibility = if (on) View.GONE else View.VISIBLE
        listenBox.visibility = if (on) View.VISIBLE else View.GONE
        mic.glyph = if (on) Glyph.STOP else Glyph.MIC
        mic.tint = if (on) Palette.badText else Palette.ink
        mic.contentDescription = if (on) "Dejar de escuchar" else "Hablar"
        if (on) partial.text = "Te escucho…"
        setLevel(0f)
    }

    fun setPartial(text: String) { partial.text = text }
    fun setLevel(v: Float) { wave.level = v }
    fun buzzMic() { mic.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }

    /** La flecha sale volando hacia arriba y vuelve a entrar desde abajo. */
    private fun pulseSend() {
        sendGlyph.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val off = ui.dp(26).toFloat()
        sendGlyph.animate().translationY(-off).alpha(0f).setDuration(150).withEndAction {
            sendGlyph.translationY = off
            sendGlyph.animate().translationY(0f).alpha(1f).setDuration(240).setInterpolator(Motion.spring).start()
        }.start()
    }
}
