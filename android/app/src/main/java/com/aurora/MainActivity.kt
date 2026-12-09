package com.aurora

import android.Manifest
import android.animation.LayoutTransition
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.text.Spannable
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

/**
 * Pantalla de Aurora: vidrio líquido sobre un fondo de aurora boreal que se mueve despacio.
 * Aurora (la esfera) refleja lo que pasa: reposo, escuchando (sigue tu voz), pensando y hablando.
 * Sus respuestas no van en burbuja: se escriben en la pantalla como un texto que aparece.
 */
class MainActivity : Activity() {
    private val teal = 0xFF2DE2B4.toInt()
    private val violet = 0xFF8B5CF6.toInt()
    private val pink = 0xFFFF6AB5.toInt()
    private val amber = 0xFFFBBF24.toInt()
    private val red = 0xFFF87171.toInt()

    private class ConnRow(val root: View, val dot: StatusDot, val status: TextView)
    private class UserMsg(val mark: SendMark, val label: TextView)
    private class Thinking(val view: View, val anim: ValueAnimator, val text: TextView)

    private lateinit var chat: LinearLayout
    private lateinit var chatScroll: ScrollView
    private lateinit var stage: LinearLayout
    private lateinit var stageOrb: AuroraOrb
    private lateinit var headerOrb: AuroraOrb
    private lateinit var subtitle: TextView
    private lateinit var connPanel: CappedScrollView
    private lateinit var hubForm: LinearLayout
    private lateinit var connCount: TextView
    private lateinit var urlField: EditText
    private lateinit var tokenField: EditText
    private lateinit var inputField: EditText
    private lateinit var listenBox: LinearLayout
    private lateinit var partialText: TextView
    private lateinit var wave: VoiceWave
    private lateinit var micBtn: GlyphView
    private lateinit var sendGlyph: GlyphView
    private lateinit var hubRow: ConnRow
    private lateinit var notifRow: ConnRow
    private lateinit var calRow: ConnRow
    private lateinit var micRow: ConnRow
    private lateinit var wakeRow: ConnRow
    private lateinit var voiceRow: ConnRow
    private lateinit var voiceForm: LinearLayout
    private lateinit var wakeForm: LinearLayout
    private lateinit var briefPill: TextView
    private lateinit var keyField: EditText
    private lateinit var carToggle: TextView
    private lateinit var connectorRows: LinearLayout
    private val extraRows = mutableListOf<ConnRow>()

    private val ears by lazy { AuroraEars(this) }
    private var rendered = 0 // cuántos mensajes de Conversation ya están pintados
    private var speakNext = false
    private var listening = false
    private var speaking = false
    private var pending = 0
    private var stageShown = true
    private val blobs = mutableListOf<View>()
    private val drift = mutableListOf<ValueAnimator>()
    private val deniedOnce = mutableSetOf<String>()

    companion object {
        /** Verdadero mientras la pantalla está abierta (los recordatorios se leen en voz alta solo entonces o en modo coche). */
        @Volatile var visible = false
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun white(alpha: Int) = Color.argb(alpha, 255, 255, 255)
    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Superficie de vidrio: degradado blanco translúcido + borde luminoso. */
    private fun glass(radius: Int, tint: Int = Color.WHITE, top: Int = 0x38, bottom: Int = 0x12, stroke: Int = 0x59) =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(top, Color.red(tint), Color.green(tint), Color.blue(tint)),
                Color.argb(bottom, Color.red(tint), Color.green(tint), Color.blue(tint)),
            ),
        ).apply {
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), Color.argb(stroke, 255, 255, 255))
        }

    private fun blob(color: Int, size: Int, x: Int, y: Int): View = View(this).apply {
        background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = dp(size / 2).toFloat()
            setColors(intArrayOf(Color.argb(170, Color.red(color), Color.green(color), Color.blue(color)), Color.argb(0, Color.red(color), Color.green(color), Color.blue(color))))
        }
        layoutParams = FrameLayout.LayoutParams(dp(size), dp(size)).apply {
            leftMargin = dp(x)
            topMargin = dp(y)
        }
    }

    private fun field(hint: String, value: String) = EditText(this).apply {
        this.hint = hint
        setText(value)
        setSingleLine(true)
        setTextColor(Color.WHITE)
        setHintTextColor(white(0x99))
        textSize = 15f
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = glass(14, top = 0x22, bottom = 0x0C, stroke = 0x40)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        }
    }

    private fun pill(label: String, tint: Int, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = glass(16, tint = tint, top = 0x55, bottom = 0x22, stroke = 0x70)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        }
        setOnClickListener { onClick() }
    }

    // ---------------------------------------------------------------- estado de Aurora

    /** La esfera y la línea de estado siempre salen de las mismas banderas, así nunca se contradicen. */
    private fun refreshOrb() {
        val (state, label) = when {
            listening -> OrbState.LISTENING to "Escuchando"
            speaking -> OrbState.SPEAKING to "Hablando"
            pending > 0 -> OrbState.THINKING to "Pensando"
            CarVoiceService.running -> OrbState.IDLE to "Modo coche. Di «Aurora»"
            else -> OrbState.IDLE to "Lista"
        }
        headerOrb.state = state
        stageOrb.state = state
        if (subtitle.text.toString() == label) return
        subtitle.animate().alpha(0f).setDuration(110).withEndAction {
            subtitle.text = label
            subtitle.animate().alpha(1f).setDuration(180).start()
        }.start()
    }

    private fun setLevel(v: Float) {
        headerOrb.level = v
        stageOrb.level = v
        wave.level = v
    }

    // ---------------------------------------------------------------- conexiones

    private fun connRow(glyph: Glyph, name: String, onClick: () -> Unit): ConnRow {
        val tile = GlyphView(this).apply {
            this.glyph = glyph
            tint = white(0xE6)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = glass(12, top = 0x26, bottom = 0x0C, stroke = 0x40)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        }
        val nameTv = TextView(this).apply {
            text = name
            textSize = 15f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val status = TextView(this).apply {
            textSize = 12f
            setTextColor(white(0x99))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(nameTv)
            addView(status)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(12) }
        }
        val dot = StatusDot(this).apply { layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)) }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(8), dp(2), dp(8))
            addView(tile)
            addView(col)
            addView(dot)
            setOnClickListener { onClick() }
        }
        return ConnRow(row, dot, status)
    }

    private fun setConn(row: ConnRow, s: DotState, text: String) {
        row.dot.state = s
        row.status.text = text
        row.status.setTextColor(
            when (s) {
                DotState.WARN -> amber
                DotState.OFF -> red
                else -> white(0x99)
            },
        )
        updateCount()
    }

    /** Estado de la voz de Aurora. Si el motor aún se está preparando, vuelve a mirar en vez de dar una falsa alarma. */
    private fun refreshVoice(attempt: Int = 0) {
        val list = AuroraVoice.voices()
        if (AuroraVoice.failed) { setConn(voiceRow, DotState.WARN, "El motor de voz del teléfono no arrancó. Toca para reintentar"); return }
        when (VoiceStatus.kind(AuroraVoice.isReady, list.size, AuroraVoice.spanishWorks())) {
            VoiceStatus.Kind.LISTED -> {
                val i = list.indexOfFirst { it.name == AuroraVoice.chosenName() }.coerceAtLeast(0)
                setConn(voiceRow, DotState.ON, "Voz ${i + 1} de ${list.size} (${list[i].lang}). Gratis")
            }
            VoiceStatus.Kind.SYSTEM_SPANISH -> setConn(voiceRow, DotState.ON, "Voz del sistema en español. Gratis")
            VoiceStatus.Kind.PREPARING -> {
                setConn(voiceRow, DotState.CHECKING, "Preparando la voz…")
                if (attempt < 10) chat.postDelayed({ refreshVoice(attempt + 1) }, 1000)
                else setConn(voiceRow, DotState.WARN, "El motor de voz no respondió. Revisa Ajustes de voz")
            }
            VoiceStatus.Kind.MISSING -> setConn(voiceRow, DotState.WARN, "Sin voz en español. Descarga una en Ajustes de voz")
        }
    }

    /** Estado de la palabra "Aurora" (modo coche). */
    private fun refreshWake() {
        val err = CarPrefs.lastError(this)
        val missing = CarPrefs.missing(this)
        when {
            CarVoiceService.running -> setConn(wakeRow, DotState.ON,
                if (WakeEngines.usingPicovoice(this)) "Escuchando «Aurora» (Picovoice)" else "Escuchando «Aurora» (Vosk, sin cuenta)")
            err.isNotEmpty() -> setConn(wakeRow, DotState.WARN, err)
            missing != null -> setConn(wakeRow, DotState.WARN, missing)
            else -> setConn(wakeRow, DotState.WARN, "Apagado. Tócala para encenderla")
        }
        carToggle.text = if (CarVoiceService.running) "Apagar modo coche" else "Encender modo coche"
    }

    /** Baja el modelo de Vosk y refresca el estado mientras avanza. */
    private fun downloadWakeVoice() {
        if (VoskModel.ready(this) || VoskModel.downloading) { refreshWake(); return }
        CarPrefs.setLastError(this, "")
        VoskModel.download(applicationContext)
        fun tick() {
            runOnUiThread {
                if (VoskModel.progress == -2) CarPrefs.setLastError(this, VoskModel.lastError)
                else if (VoskModel.ready(this)) CarPrefs.setLastError(this, "")
                refreshWake()
                if (VoskModel.downloading) carToggle.postDelayed({ tick() }, 700)
            }
        }
        tick()
    }

    private fun toggleCar() {
        if (CarVoiceService.running) {
            CarVoiceService.stop(this)
            carToggle.postDelayed({ refreshWake() }, 500)
            return
        }
        CarPrefs.setAccessKey(this, keyField.text.toString())
        val missing = CarPrefs.missing(this)
        if (missing != null) { CarPrefs.setLastError(this, missing); refreshWake(); return }
        if (!granted(Manifest.permission.RECORD_AUDIO)) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2); return }
        CarPrefs.setLastError(this, "")
        CarVoiceService.start(this)
        startActivity(Intent(this, CarActivity::class.java))
        carToggle.postDelayed({ refreshWake(); refreshStatus() }, 900)
    }

    private fun allRows() = listOf(hubRow, notifRow, calRow, micRow, voiceRow, wakeRow) + extraRows

    private fun updateCount() {
        val rows = allRows()
        connCount.text = "${rows.count { it.dot.state == DotState.ON }} de ${rows.size}"
    }

    /** Conectores del hub (Notion, etc.): una fila por cada uno, con el estado que informa el hub. */
    private fun loadConnectors() {
        HubClient.get("/connectors") { r ->
            if (!r.ok) return@get
            val list = runCatching { org.json.JSONArray(r.body) }.getOrNull() ?: return@get
            runOnUiThread {
                connectorRows.removeAllViews()
                extraRows.clear()
                for (i in 0 until list.length()) {
                    val o = list.getJSONObject(i)
                    val row = connRow(Glyph.NETWORK, o.optString("name")) {}
                    connectorRows.addView(row.root)
                    extraRows.add(row)
                    val state = when (o.optString("state")) {
                        "on" -> DotState.ON
                        "warn" -> DotState.WARN
                        else -> DotState.OFF
                    }
                    setConn(row, state, o.optString("detail"))
                    row.root.alpha = 0f
                    row.root.translationY = dp(10).toFloat()
                    row.root.animate().alpha(1f).translationY(0f).setStartDelay(60L * i).setDuration(260).start()
                }
                updateCount()
            }
        }
    }

    private fun refreshStatus() {
        HubClient.load(this)
        val access = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")?.contains(packageName) == true
        setConn(
            notifRow,
            if (access) DotState.ON else DotState.WARN,
            if (access) "Lee WhatsApp y tus demás apps" else "Falta el acceso. Tócalo para darlo",
        )
        val cal = granted(Manifest.permission.READ_CALENDAR) && granted(Manifest.permission.WRITE_CALENDAR)
        setConn(
            calRow,
            if (cal) DotState.ON else DotState.WARN,
            if (cal) "Agenda citas en tu teléfono" else "Falta el permiso. Tócalo para darlo",
        )
        val mic = granted(Manifest.permission.RECORD_AUDIO)
        setConn(
            micRow,
            if (mic) DotState.ON else DotState.WARN,
            if (mic) "Te escucha cuando le hablas" else "Falta el permiso. Tócalo para darlo",
        )
        refreshWake()
        refreshVoice()
        if (HubClient.token.isEmpty()) {
            connectorRows.removeAllViews()
            extraRows.clear()
            setConn(hubRow, DotState.WARN, "Falta la contraseña. Tócalo para escribirla")
        } else {
            setConn(hubRow, DotState.CHECKING, "Conectando…")
            HubClient.get("/ping") { r ->
                runOnUiThread {
                    val host = Uri.parse(HubClient.base).host ?: HubClient.base
                    when {
                        r.ok -> { setConn(hubRow, DotState.ON, "Conectado a $host"); loadConnectors() }
                        r.code == 401 -> setConn(hubRow, DotState.WARN, "Contraseña incorrecta")
                        else -> {
                            setConn(hubRow, DotState.OFF, "Sin conexión con $host")
                            connectorRows.removeAllViews()
                            extraRows.clear()
                            updateCount()
                        }
                    }
                }
            }
        }
    }

    private fun askPermission(key: String, perms: Array<String>, code: Int) {
        if (perms.all { granted(it) }) return
        if (key in deniedOnce) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } else {
            requestPermissions(perms, code)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.any { it != PackageManager.PERMISSION_GRANTED }) {
            if (requestCode == 2) deniedOnce.add("mic")
            if (requestCode == 3) deniedOnce.add("cal")
            if (requestCode == 4) deniedOnce.add("calls")
        }
        refreshStatus()
    }

    private fun toggleConn() {
        val show = connPanel.visibility != View.VISIBLE
        connPanel.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        allRows().forEachIndexed { i, row ->
            row.root.alpha = 0f
            row.root.translationY = dp(10).toFloat()
            row.root.animate().alpha(1f).translationY(0f).setStartDelay(50L * i + 40L).setDuration(260)
                .setInterpolator(DecelerateInterpolator()).start()
        }
    }

    // ---------------------------------------------------------------- conversación

    private fun scrollToEnd() { chatScroll.scrollTo(0, chat.bottom) }

    private fun hideStage() {
        if (!stageShown) return
        stageShown = false
        stage.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(220).withEndAction { stage.visibility = View.GONE }.start()
        headerOrb.alpha = 0f
        headerOrb.visibility = View.VISIBLE
        headerOrb.animate().alpha(1f).setDuration(320).start()
    }

    /** El mensaje del usuario sube desde la barra de entrada; debajo, una marca indica si llegó. */
    private fun addUserMessage(text: String): UserMsg {
        val bubble = TextView(this).apply {
            this.text = text
            textSize = 16f
            setTextColor(Color.WHITE)
            setTextIsSelectable(true)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            maxWidth = dp(300)
            background = glass(22, tint = teal, top = 0x66, bottom = 0x30, stroke = 0x80)
        }
        val mark = SendMark(this).apply { layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)) }
        val label = TextView(this).apply {
            this.text = "Enviando"
            textSize = 11f
            setTextColor(white(0x8C))
            setPadding(dp(5), 0, 0, 0)
        }
        val status = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), dp(4), 0)
            addView(mark)
            addView(label)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            addView(bubble)
            addView(status)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.END
                topMargin = dp(10)
                bottomMargin = dp(6)
            }
            alpha = 0f
            translationY = dp(36).toFloat()
        }
        chat.addView(box)
        box.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(DecelerateInterpolator(1.8f)).start()
        chatScroll.post { chatScroll.smoothScrollTo(0, chat.bottom) }
        return UserMsg(mark, label)
    }

    /** "Pensando" con un brillo que recorre las letras. */
    private fun addThinking(): Thinking {
        val tv = TextView(this).apply {
            text = "Pensando"
            textSize = 16f
            setTextColor(white(0x99))
            setPadding(dp(2), dp(8), dp(2), dp(8))
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val width = tv.paint.measureText("Pensando")
        val anim = ValueAnimator.ofFloat(-width, width * 2f).apply {
            duration = 1500
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val x = it.animatedValue as Float
                tv.paint.shader = LinearGradient(
                    x, 0f, x + width, 0f,
                    intArrayOf(white(0x80), Color.WHITE, white(0x80)),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP,
                )
                tv.invalidate()
            }
        }
        tv.alpha = 0f
        chat.addView(tv)
        tv.animate().alpha(1f).setDuration(240).start()
        anim.start()
        chatScroll.post { chatScroll.smoothScrollTo(0, chat.bottom) }
        return Thinking(tv, anim, tv)
    }

    private fun addAuroraMessage(text: String, ok: Boolean, animate: Boolean = true) {
        val tv = TextView(this).apply {
            textSize = 17f
            setTextColor(if (ok) white(0xF2) else amber)
            setLineSpacing(0f, 1.2f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setTextIsSelectable(true)
            setPadding(dp(2), dp(8), dp(28), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            translationY = dp(8).toFloat()
        }
        chat.addView(tv)
        tv.animate().translationY(0f).setDuration(280).setInterpolator(DecelerateInterpolator()).start()
        if (animate) typewrite(tv, text) else tv.text = text
    }

    /** Escribe el texto de a poco. El texto completo ya está puesto (solo se oculta el final), así no se reacomoda. */
    private fun typewrite(tv: TextView, full: String) {
        tv.text = full
        val sp = tv.text as? Spannable
        if (!ValueAnimator.areAnimatorsEnabled() || full.length < 4 || sp == null) {
            scrollToEnd()
            return
        }
        val hide = ForegroundColorSpan(Color.TRANSPARENT)
        sp.setSpan(hide, 0, full.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        ValueAnimator.ofInt(0, full.length).apply {
            duration = (full.length * 14L).coerceIn(350L, 1600L)
            interpolator = LinearInterpolator()
            addUpdateListener {
                val n = it.animatedValue as Int
                if (n >= full.length) sp.removeSpan(hide) else sp.setSpan(hide, n, full.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                scrollToEnd()
            }
            start()
        }
    }

    /** La flecha sale volando hacia arriba y vuelve a entrar desde abajo. */
    private fun sendPulse() {
        sendGlyph.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val off = dp(26).toFloat()
        sendGlyph.animate().translationY(-off).alpha(0f).setDuration(150).withEndAction {
            sendGlyph.translationY = off
            sendGlyph.animate().translationY(0f).alpha(1f).setDuration(240).setInterpolator(OvershootInterpolator(1.6f)).start()
        }.start()
    }

    private fun send(input: EditText) {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        val speak = speakNext // por voz: la respuesta se pide corta y se lee en voz alta
        speakNext = false
        input.setText("")
        hideStage()
        sendPulse()
        syncConversation()
        val msg = addUserMessage(text)
        Conversation.add(Conversation.Msg(true, text)); rendered = Conversation.size()
        val thinking = addThinking()
        pending++
        refreshOrb()
        HubClient.post("/utterance", JSONObject().put("text", text).put("voice", speak).toString()) { r ->
            val json = if (r.ok) runCatching { JSONObject(r.body) }.getOrNull() else null
            val reply = if (r.ok) json?.optString("reply")?.takeIf { it.isNotEmpty() } ?: r.body else HubClient.explain(r)
            val awaiting = json?.optBoolean("awaiting", false) == true
            runOnUiThread {
                pending--
                thinking.anim.cancel()
                thinking.text.paint.shader = null
                chat.removeView(thinking.view)
                msg.mark.state = if (r.ok) MarkState.DONE else MarkState.FAILED
                msg.label.text = if (r.ok) "Entregado" else "No llegó"
                addAuroraMessage(reply, r.ok)
                Conversation.add(Conversation.Msg(false, reply, r.ok)); rendered = Conversation.size()
                if (speak) {
                    // si Aurora pregunta "¿lo envío?", escucha la contestación sin que toques el micrófono
                    AuroraVoice.say(reply) { if (awaiting && !listening) listen() }
                }
                refreshOrb()
            }
        }
    }

    /** Pinta lo que el modo coche conversó mientras la pantalla no lo mostraba. */
    private fun syncConversation() {
        val all = Conversation.all()
        if (all.size <= rendered) return
        hideStage()
        for (m in all.drop(rendered)) {
            if (m.mine) addUserMessage(m.text).also { it.mark.state = MarkState.DONE; it.label.text = "Entregado" }
            else addAuroraMessage(m.text, m.ok, animate = false)
        }
        rendered = all.size
    }

    // ---------------------------------------------------------------- construcción

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HubClient.load(this)
        window.statusBarColor = 0xFF0B1026.toInt()
        window.navigationBarColor = 0xFF1B1040.toInt()
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_CALENDAR)
            add(Manifest.permission.WRITE_CALENDAR)
        }.filter { !granted(it) }
        if (wanted.isNotEmpty()) requestPermissions(wanted.toTypedArray(), 1)
        AuroraVoice.init(this)
        AuroraVoice.onSpeaking = { on -> runOnUiThread { speaking = on; refreshOrb() } }

        // Cabecera: nombre y estado a la izquierda; esfera pequeña y conexiones a la derecha
        val title = TextView(this).apply {
            text = "Aurora"
            textSize = 30f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            letterSpacing = 0.04f
        }
        subtitle = TextView(this).apply {
            text = "Lista"
            textSize = 13f
            setTextColor(white(0xA6))
        }
        val titleBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(subtitle)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerOrb = AuroraOrb(this).apply {
            visibility = View.INVISIBLE
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply { rightMargin = dp(6) }
        }
        connCount = TextView(this).apply {
            text = "0 de 6"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(dp(6), 0, 0, 0)
        }
        val connBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(9), dp(14), dp(9))
            background = glass(22, top = 0x2A, bottom = 0x10)
            contentDescription = "Conexiones"
            addView(GlyphView(context).apply {
                glyph = Glyph.NETWORK
                tint = white(0xEB)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })
            addView(connCount)
            setOnClickListener { toggleConn() }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(titleBox)
            addView(headerOrb)
            addView(connBtn)
        }

        // Conexiones: una fila por servicio, como los conectores de Claude
        urlField = field("http://nombre-del-hub:8765", HubClient.base)
        tokenField = field("Contraseña del hub", HubClient.token)
        hubForm = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (HubClient.token.isEmpty()) View.VISIBLE else View.GONE
            addView(urlField)
            addView(tokenField)
            addView(pill("Guardar y probar conexión", teal) {
                HubClient.save(this@MainActivity, urlField.text.toString().trim(), tokenField.text.toString().trim())
                refreshStatus()
            })
        }
        hubRow = connRow(Glyph.NETWORK, "Hub de Aurora") {
            hubForm.visibility = if (hubForm.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        notifRow = connRow(Glyph.BELL, "Notificaciones") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        calRow = connRow(Glyph.CALENDAR, "Calendario") {
            askPermission("cal", arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), 3)
        }
        micRow = connRow(Glyph.MIC, "Micrófono") {
            askPermission("mic", arrayOf(Manifest.permission.RECORD_AUDIO), 2)
        }
        keyField = field("Opcional: clave de Picovoice (más preciso)", CarPrefs.accessKey(this)).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        carToggle = pill("Encender modo coche", teal) { toggleCar() }
        fun briefLabel() = if (CarPrefs.briefing(this)) "Resumen al subir: SÍ" else "Resumen al subir: NO"
        briefPill = pill(briefLabel(), teal) {
            CarPrefs.setBriefing(this, !CarPrefs.briefing(this))
            briefPill.text = briefLabel()
        }
        wakeForm = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(pill("Descargar la voz de la palabra (40 MB, gratis)", pink) { downloadWakeVoice() })
            addView(keyField)
            addView(pill("Elegir archivo de la palabra", violet) {
                startActivityForResult(
                    Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),
                    8,
                )
            })
            addView(pill("Permitir llamadas y contactos", violet) {
                askPermission("calls", arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE), 4)
            })
            addView(briefPill)
            addView(carToggle)
        }
        voiceForm = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(pill("Probar voz", teal) { AuroraVoice.sample() })
            addView(pill("Siguiente voz", violet) {
                AuroraVoice.next()
                refreshVoice()
                AuroraVoice.sample()
            })
            addView(pill("Descargar más voces", pink) {
                runCatching { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
                    .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            })
        }
        voiceRow = connRow(Glyph.VOICE, "Voz de Aurora") {
            if (AuroraVoice.failed) AuroraVoice.retry()
            refreshVoice()
            voiceForm.visibility = if (voiceForm.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        wakeRow = connRow(Glyph.MIC, "Palabra «Aurora»") {
            wakeForm.visibility = if (wakeForm.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        connectorRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val connInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(10))
            layoutTransition = LayoutTransition().apply {
                enableTransitionType(LayoutTransition.CHANGING)
                setDuration(220)
            }
            addView(TextView(context).apply {
                text = "Conexiones"
                textSize = 14f
                setTextColor(white(0xB3))
                setPadding(dp(2), 0, 0, dp(4))
            })
            addView(hubRow.root)
            addView(hubForm)
            addView(notifRow.root)
            addView(calRow.root)
            addView(micRow.root)
            addView(voiceRow.root)
            addView(voiceForm)
            addView(wakeRow.root)
            addView(wakeForm)
            addView(connectorRows)
        }
        connPanel = CappedScrollView(this, (resources.displayMetrics.heightPixels * 0.6f).toInt()).apply {
            isVerticalScrollBarEnabled = false
            addView(connInner)
            background = glass(24)
            visibility = if (HubClient.token.isEmpty()) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            }
        }

        // Conversación. Al principio solo hay una invitación a hablar, con la esfera grande.
        stageOrb = AuroraOrb(this).apply { layoutParams = LinearLayout.LayoutParams(dp(210), dp(210)) }
        fun suggestion(label: String, auto: Boolean, prefix: String) = TextView(this).apply {
            text = label
            textSize = 14f
            setTextColor(white(0xE6))
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = glass(20, top = 0x26, bottom = 0x0E, stroke = 0x4D)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
            setOnClickListener {
                if (auto) {
                    inputField.setText(prefix)
                    send(inputField)
                } else {
                    inputField.setText(prefix)
                    inputField.setSelection(prefix.length)
                    inputField.requestFocus()
                }
            }
        }
        stage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
            addView(stageOrb)
            addView(TextView(context).apply {
                text = "Dime qué necesitas"
                textSize = 24f
                setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            })
            addView(TextView(context).apply {
                text = "No envío nada sin que lo confirmes."
                textSize = 13f
                setTextColor(white(0x99))
                setPadding(0, dp(4), 0, dp(10))
            })
            addView(suggestion("¿Qué me escribieron?", true, "¿Qué me escribieron?"))
            addView(suggestion("Recuérdame algo", false, "Recuérdame "))
            addView(suggestion("Agenda una cita", false, "Agéndame "))
        }
        chat = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            addView(stage)
        }
        chatScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(chat)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Barra de entrada: al escuchar, el campo de texto se cambia por las barras de voz
        inputField = EditText(this).apply {
            hint = "Escríbele a Aurora"
            setTextColor(Color.WHITE)
            setHintTextColor(white(0x99))
            textSize = 16f
            background = null
            maxLines = 4
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(dp(8), dp(10), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        partialText = TextView(this).apply {
            textSize = 14f
            setTextColor(white(0xD9))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            setPadding(dp(8), 0, dp(8), 0)
        }
        wave = VoiceWave(this).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(26)) }
        listenBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(partialText)
            addView(wave)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        micBtn = GlyphView(this).apply {
            glyph = Glyph.MIC
            tint = white(0xF2)
            contentDescription = "Hablar"
            setPadding(dp(11), dp(11), dp(11), dp(11))
            background = glass(22, top = 0x2A, bottom = 0x10)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(6) }
            setOnClickListener { listen() }
        }
        sendGlyph = GlyphView(this).apply {
            glyph = Glyph.SEND
            tint = Color.WHITE
            setPadding(dp(11), dp(11), dp(11), dp(11))
            layoutParams = FrameLayout.LayoutParams(dp(44), dp(44))
        }
        val sendBtn = FrameLayout(this).apply {
            contentDescription = "Enviar"
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(teal, violet)).apply { shape = GradientDrawable.OVAL }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            addView(sendGlyph)
            setOnClickListener { send(inputField) }
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(6), dp(6))
            background = glass(30, top = 0x30, bottom = 0x14, stroke = 0x66)
            layoutTransition = LayoutTransition().apply {
                enableTransitionType(LayoutTransition.CHANGING)
                setDuration(200)
            }
            addView(inputField)
            addView(listenBox)
            addView(micBtn)
            addView(sendBtn)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
            layoutTransition = LayoutTransition().apply {
                enableTransitionType(LayoutTransition.CHANGING)
                setDuration(240)
            }
            addView(header)
            addView(connPanel)
            addView(chatScroll)
            addView(bar)
        }

        blobs.add(blob(teal, 340, -90, 40))
        blobs.add(blob(violet, 380, 120, 260))
        blobs.add(blob(pink, 300, -60, 520))
        val root = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0B1026.toInt(), 0xFF0F2A3D.toInt(), 0xFF1B1040.toInt()))
            blobs.forEach { addView(it) }
            addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(root)
    }

    // ---------------------------------------------------------------- voz

    private fun showListeningUi(on: Boolean) {
        inputField.visibility = if (on) View.GONE else View.VISIBLE
        listenBox.visibility = if (on) View.VISIBLE else View.GONE
        micBtn.glyph = if (on) Glyph.STOP else Glyph.MIC
        micBtn.tint = if (on) teal else white(0xF2)
        micBtn.contentDescription = if (on) "Dejar de escuchar" else "Hablar"
        if (on) partialText.text = "Te escucho…"
        setLevel(0f)
    }

    private fun stopListeningState() {
        listening = false
        showListeningUi(false)
        refreshOrb()
    }

    /** Micrófono: usa el oído compartido (AuroraEars) y muestra barras de voz y lo que va entendiendo. */
    private fun listen() {
        if (listening) {
            ears.stop()
            return
        }
        if (!granted(Manifest.permission.RECORD_AUDIO)) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
            return
        }
        if (CarVoiceService.running) {
            hideStage()
            addAuroraMessage("El modo coche está usando el micrófono. Apágalo para hablar desde aquí.", false)
            return
        }
        micBtn.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        AuroraVoice.stop() // no escucharse a sí misma
        listening = true
        showListeningUi(true)
        refreshOrb()
        ears.listen(object : AuroraEars.Callbacks {
            override fun onLevel(v: Float) { runOnUiThread { setLevel(v) } }
            override fun onPartial(t: String) { runOnUiThread { partialText.text = t } }
            override fun onText(t: String?) {
                runOnUiThread {
                    stopListeningState()
                    if (t.isNullOrBlank()) {
                        hideStage()
                        addAuroraMessage(AuroraEars.describe(SpeechRecognizer.ERROR_NO_MATCH), false)
                    } else {
                        sendSpoken(t)
                    }
                }
            }

            override fun onError(code: Int, message: String) {
                runOnUiThread {
                    stopListeningState()
                    if (AuroraEars.worthDialog(code)) {
                        startGoogleDialog()
                    } else {
                        hideStage()
                        addAuroraMessage(message, false)
                    }
                }
            }
        })
    }

    private fun sendSpoken(said: String) {
        speakNext = true
        inputField.setText(said)
        send(inputField)
    }

    /** Último recurso: la pantalla de voz de Google (la misma de "Hey Google"), sin barras propias. */
    private fun startGoogleDialog() {
        try {
            startActivityForResult(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX"),
                7,
            )
        } catch (e: Exception) {
            hideStage()
            addAuroraMessage("Este teléfono no tiene reconocimiento de voz. Instala o activa la app Google.", false)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 8 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            runCatching {
                contentResolver.openInputStream(uri)?.use { i -> CarPrefs.keywordFile(this).outputStream().use { o -> i.copyTo(o) } }
            }.onFailure { CarPrefs.setLastError(this, "No pude leer el archivo de la palabra") }
            CarPrefs.setAccessKey(this, keyField.text.toString())
            if (CarPrefs.hasKeyword(this)) CarPrefs.setLastError(this, "")
            refreshWake()
            return
        }
        if (requestCode != 7 || resultCode != RESULT_OK) return
        val said = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!said.isNullOrBlank()) sendSpoken(said)
    }

    // ---------------------------------------------------------------- ciclo de vida

    override fun onResume() {
        super.onResume()
        visible = true
        Conversation.onAdd = { chat.post { syncConversation() } } // diferido: send() actualiza `rendered` justo después de añadir
        syncConversation()
        refreshOrb()
        refreshStatus()
        chat.postDelayed({ refreshVoice() }, 1500) // el motor de voz tarda un momento en listar sus voces
        // El fondo se mueve muy despacio, como luz que se desplaza; se pausa fuera de pantalla.
        if (ValueAnimator.areAnimatorsEnabled() && drift.isEmpty()) {
            blobs.forEachIndexed { i, b ->
                val sign = if (i % 2 == 0) 1f else -1f
                drift.add(
                    ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = 15000L + i * 5000L
                        repeatCount = ValueAnimator.INFINITE
                        repeatMode = ValueAnimator.REVERSE
                        interpolator = AccelerateDecelerateInterpolator()
                        addUpdateListener {
                            val t = (it.animatedValue as Float) - 0.5f
                            b.translationX = dp(44) * t * sign
                            b.translationY = dp(36) * t * (if (i == 1) -1f else 1f)
                        }
                        start()
                    },
                )
            }
        }
    }

    override fun onPause() {
        drift.forEach { it.cancel() }
        drift.clear()
        if (listening) {
            ears.cancel()
            stopListeningState()
        }
        visible = false
        Conversation.onAdd = null
        super.onPause()
    }

    override fun onDestroy() {
        ears.cancel()
        AuroraVoice.onSpeaking = null
        super.onDestroy()
    }
}
