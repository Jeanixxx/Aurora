package com.aurora

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.LinearGradient
import android.graphics.Shader
import android.text.Spannable
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * La conversación. Tus mensajes van en una burbuja lila muy suave; las respuestas de Aurora no llevan burbuja:
 * se escriben sobre la pantalla como cuando alguien te habla.
 */
class ChatLog(private val ctx: Context, private val ui: Ui) {
    class UserMsg(val mark: SendMark, val label: TextView)
    class Thinking(val view: View, val anim: ValueAnimator, val text: TextView)

    val column = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, ui.dp(8), 0, ui.dp(8))
    }
    /**
     * 0.24.2: el chat baja con una animación propia, no con smoothScrollTo. Mientras ScrollView anima su propio desplazamiento,
     * un dedo que toca la pantalla se vuelve suyo entero (también si va de lado) y no deja cambiar de ventana: mientras Aurora
     * iba escribiendo su respuesta línea por línea, deslizar a otra ventana no hacía nada. Al tocar, la animación se detiene.
     */
    private var glide: ValueAnimator? = null
    val scroll = object : ScrollView(ctx) {
        override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
            if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) glide?.cancel()
            return super.dispatchTouchEvent(ev)
        }
    }.apply {
        isVerticalScrollBarEnabled = false
        // 0.24.2: lo que sube se desvanece bajo el nombre de la ventana en lugar de cortarse en seco contra él
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(ui.dp(28))
        addView(column)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
    }

    fun scrollToEnd() { scroll.post { scroll.scrollTo(0, column.bottom) } }   // después de medir lo recién agregado
    private fun follow() { scroll.post { glideToEnd() } }

    /** Baja hasta el final en 250 ms (sin animaciones del sistema, de golpe). */
    private fun glideToEnd() {
        glide?.cancel()
        val end = (column.height - (scroll.height - scroll.paddingTop - scroll.paddingBottom)).coerceAtLeast(0)
        val from = scroll.scrollY
        if (end == from) return
        if (!ValueAnimator.areAnimatorsEnabled()) { scroll.scrollTo(0, end); return }
        glide = ValueAnimator.ofInt(from, end).apply {
            duration = 250
            interpolator = android.view.animation.DecelerateInterpolator(1.5f)
            addUpdateListener { scroll.scrollTo(0, it.animatedValue as Int) }
            start()
        }
    }

    /** Tu mensaje sube desde la barra de entrada; debajo, una marca indica si llegó. */
    fun addUser(text: String): UserMsg {
        val bubble = TextView(ctx).apply {
            this.text = text
            textSize = 16f
            setTextColor(Palette.ink)
            setTextIsSelectable(true)
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
            maxWidth = ui.dp(300)
            background = ui.fill(Palette.bubble, 22)
        }
        val mark = SendMark(ctx).apply { layoutParams = LinearLayout.LayoutParams(ui.dp(14), ui.dp(14)) }
        val label = TextView(ctx).apply {
            this.text = "Enviando"
            textSize = 12f
            setTextColor(Palette.mist)
            setPadding(ui.dp(5), 0, 0, 0)
        }
        val status = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ui.dp(4), ui.dp(4), 0)
            addView(mark)
            addView(label)
        }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            addView(bubble)
            addView(status)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.END
                topMargin = ui.dp(10)
                bottomMargin = ui.dp(6)
            }
            alpha = 0f
            translationY = ui.dp(36).toFloat()
        }
        column.addView(box)
        box.animate().alpha(1f).translationY(0f).setDuration(280).setInterpolator(Motion.ease).start()
        follow()
        return UserMsg(mark, label)
    }

    /** «Pensando» con un brillo que recorre las letras. */
    fun addThinking(): Thinking {
        val tv = TextView(ctx).apply {
            text = "Pensando"
            textSize = 16f
            setTextColor(Palette.mist)
            setPadding(ui.dp(2), ui.dp(8), ui.dp(2), ui.dp(8))
            typeface = ui.light
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val width = tv.paint.measureText("Pensando")
        val shine = LinearGradient(0f, 0f, width, 0f,
            intArrayOf(Palette.alpha(Palette.mist, 0xD0), Palette.lilac, Palette.alpha(Palette.mist, 0xD0)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        val shift = android.graphics.Matrix()
        tv.paint.shader = shine
        val anim = ValueAnimator.ofFloat(-width, width * 2f).apply {
            duration = 1500
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                shift.setTranslate(it.animatedValue as Float, 0f)
                shine.setLocalMatrix(shift)
                tv.invalidate()
            }
        }
        tv.alpha = 0f
        column.addView(tv)
        tv.animate().alpha(1f).setDuration(240).start()
        anim.start()
        follow()
        return Thinking(tv, anim, tv)
    }

    fun removeThinking(t: Thinking) {
        t.anim.cancel()
        t.text.paint.shader = null
        column.removeView(t.view)
    }

    /** La línea que Aurora está «cantando» ahora (null al terminar): la ventana en la que estés puede mostrarla como subtítulo. */
    var onLine: ((String?) -> Unit)? = null
    private var lastAurora: TextView? = null
    private var singing: Song? = null

    /** Una respuesta a media canción. Se termina de golpe si llega otra, si la tocas o si se cierra la pantalla. */
    private inner class Song(val tv: TextView, val sp: Spannable, val spans: List<Any>) {
        var step: Runnable? = null
        fun finish() {
            step?.let { tv.removeCallbacks(it) }
            step = null
            spans.forEach { sp.removeSpan(it) }   // todo queda en tinta firme
            if (singing === this) { singing = null; onLine?.invoke(null) }
        }
    }

    /** Las respuestas de Aurora se leen como la letra de una canción: línea por línea, la actual brilla y lo dicho queda firme.
     *  [reading]: nadie la está oyendo (la escribiste): avanza al ritmo de lectura, no al de la voz. */
    fun addAurora(text: String, ok: Boolean, animate: Boolean = true, announce: Boolean = false, reading: Boolean = announce) {
        singing?.finish()
        lastAurora?.animate()?.alpha(0.72f)?.setDuration(280)?.setInterpolator(Motion.ease)?.start()   // 0.24.1: .72 se sigue leyendo (con .55 no llegaba a 4.5:1 de día)   // lo anterior se aparta para que lo nuevo sea lo importante
        val tv = auroraText(if (ok) Palette.ink else Palette.warnText, announce)
        column.addView(tv)
        lastAurora = tv
        tv.animate().translationY(0f).setDuration(280).setInterpolator(Motion.ease).start()
        sing(tv, text, if (ok) Palette.ink else Palette.warnText, animate, reading)
    }

    /**
     * 0.28: lo que Aurora anotó, a la vista, debajo de su respuesta: una tarjeta por cosa con su tipo (con el color de la
     * Agenda), el texto y su día y hora. Tocar una la abre en la Agenda.
     */
    fun addReceipt(lines: List<ReceiptLine>, onOpen: (ReceiptLine) -> Unit) {
        if (lines.isEmpty()) return
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(18), 0, ui.dp(18), ui.dp(10))
            alpha = 0f
            translationY = ui.dp(6).toFloat()
        }
        for (l in lines) {
            val accent = l.tone?.let { when (it) { Tone.OVERDUE -> Palette.rose; Tone.REMINDER -> Palette.lilac; Tone.TASK -> Palette.mint; Tone.EVENT -> Palette.peach } } ?: Palette.peach
            val bar = View(ctx).apply {
                background = ui.fill(accent, 2)
                layoutParams = LinearLayout.LayoutParams(ui.dp(4), ViewGroup.LayoutParams.MATCH_PARENT).apply { rightMargin = ui.dp(12) }
            }
            val top = TextView(ctx).apply {
                text = "${l.verb} · ${l.kind}" + (l.whenText?.let { " · $it" } ?: "")
                textSize = 12f
                setTextColor(Palette.mist)
            }
            val title = TextView(ctx).apply {
                text = l.title
                textSize = 16f
                setTextColor(Palette.ink)
                typeface = ui.medium
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val text = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(top)
                addView(title)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            box.addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ui.card(14)
                setPadding(ui.dp(12), ui.dp(10), ui.dp(14), ui.dp(10))
                minimumHeight = ui.dp(48)
                contentDescription = Receipt.spoken(l)
                addView(bar)
                addView(text)
                setOnClickListener { onOpen(l) }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = ui.dp(6) }
            })
        }
        column.addView(box)
        box.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(Motion.ease).start()
        followIfNear()
    }

    /**
     * 0.25: la respuesta en vivo. El hub manda frase por frase (/utterance/stream) y cada una aparece en cuanto Claude la
     * escribe: lo ya dicho en tinta y la frase nueva en el lila de texto. Al cerrar, [endLive] deja el texto final completo.
     */
    inner class Live internal constructor(val tv: TextView) {
        internal val sentences = mutableListOf<String>()
    }

    /** Primera frase de una respuesta en vivo: crea su renglón igual que [addAurora], pero sin canción. */
    fun beginLive(announce: Boolean): Live {
        singing?.finish()
        lastAurora?.animate()?.alpha(0.72f)?.setDuration(280)?.setInterpolator(Motion.ease)?.start()
        val tv = auroraText(Palette.ink, announce)
        column.addView(tv)
        lastAurora = tv
        tv.animate().translationY(0f).setDuration(280).setInterpolator(Motion.ease).start()
        return Live(tv)
    }

    fun appendLive(live: Live, sentence: String) {
        val s = sentence.trim()
        if (s.isEmpty()) return
        live.sentences.add(s)
        val shown = LiveText.render(live.sentences)
        live.tv.setText(shown.text, TextView.BufferType.SPANNABLE)
        (live.tv.text as? Spannable)?.let { sp ->
            if (shown.newestStart > 0) sp.setSpan(ForegroundColorSpan(Palette.ink), 0, shown.newestStart, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(ForegroundColorSpan(Palette.lilacInk), shown.newestStart, sp.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        onLine?.invoke(s)
        followIfNear()
    }

    /** El cierre: el texto completo que mandó el hub, todo en tinta firme (o en el tono de aviso si falló). */
    fun endLive(live: Live, text: String, ok: Boolean) {
        live.tv.setTextColor(if (ok) Palette.ink else Palette.warnText)
        sing(live.tv, text, if (ok) Palette.ink else Palette.warnText, animate = false, reading = true)
        onLine?.invoke(null)
    }

    /** Al cerrar la pantalla: nada queda corriendo atado a vistas que ya no existen. */
    fun stop() { singing?.finish(); glide?.cancel() }

    /** El renglón de una respuesta de Aurora: letra grande con serifa, centrada y sin burbuja. */
    private fun auroraText(color: Int, announce: Boolean): TextView {
        val tv = TextView(ctx).apply {
            if (announce) accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(color)
            setLineSpacing(0f, 1.35f)
            typeface = ui.serif
            setTextIsSelectable(true)
            setPadding(ui.dp(12), ui.dp(14), ui.dp(12), ui.dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            translationY = ui.dp(8).toFloat()
        }
        tv.setOnClickListener { singing?.takeIf { it.tv === tv }?.finish() }   // tocarla la muestra completa
        return tv
    }

    /** Pone una línea por renglón. Con animación, cada una se enciende a su tiempo; sin ella, todas quedan firmes. */
    private fun sing(tv: TextView, full: String, color: Int, animate: Boolean, reading: Boolean) {
        val lines = LyricsText.lines(full).ifEmpty { listOf(full) }
        tv.setText(lines.joinToString("\n"), TextView.BufferType.SPANNABLE)   // sin esto no hay dónde pintar cada línea
        val sp = tv.text as? Spannable
        if (!animate || !ValueAnimator.areAnimatorsEnabled() || sp == null) { followIfNear(); return }
        val starts = lines.runningFold(0) { at, l -> at + l.length + 1 }
        val said = ForegroundColorSpan(color)
        val now = ForegroundColorSpan(Palette.lilacInk)   // el lila de texto (el de relleno no se lee de día)
        val next = ForegroundColorSpan(Palette.mist)   // lo que falta, en el gris de texto secundario (legible de día y de noche)
        val song = Song(tv, sp, listOf(said, now, next))
        singing = song
        fun show(i: Int) {
            if (singing !== song) return
            if (i >= lines.size) { song.finish(); followIfNear(); return }
            // lo ya dicho en tinta, la línea actual con un tono de aurora, lo que falta apagado
            val end = starts[i] + lines[i].length
            if (starts[i] > 0) sp.setSpan(said, 0, starts[i], Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            sp.setSpan(now, starts[i], end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (end + 1 < sp.length) sp.setSpan(next, end + 1, sp.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) else sp.removeSpan(next)
            onLine?.invoke(lines[i])
            followIfNear()
            val step = Runnable { show(i + 1) }
            song.step = step
            tv.postDelayed(step, LyricsText.millis(lines[i], reading))
        }
        show(0)
    }

    /** Baja al final solo si ya estabas cerca: si subiste a leer algo, no te lo quita de enfrente. */
    private fun followIfNear() = scroll.post {
        if (scroll.scrollY + scroll.height >= column.height - ui.dp(320)) glideToEnd()
    }
}
