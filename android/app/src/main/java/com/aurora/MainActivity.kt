package com.aurora

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.util.Locale

/**
 * Pantalla de Aurora con estilo "vidrio líquido": fondo de aurora boreal con luces difusas y
 * superficies translúcidas con borde luminoso. (Android no permite refracción real entre vistas;
 * esto es una aproximación de vidrio esmerilado con degradados.)
 */
class MainActivity : Activity() {
    private val teal = 0xFF2DE2B4.toInt()
    private val violet = 0xFF8B5CF6.toInt()
    private val pink = 0xFFFF6AB5.toInt()
    private val green = 0xFF4ADE80.toInt()
    private val amber = 0xFFFBBF24.toInt()
    private val red = 0xFFF87171.toInt()
    private val gray = 0xFF9CA3AF.toInt()

    private lateinit var chat: LinearLayout
    private lateinit var chatScroll: ScrollView
    private lateinit var settings: LinearLayout
    private lateinit var hubChip: TextView
    private lateinit var notifChip: TextView
    private lateinit var urlField: EditText
    private lateinit var tokenField: EditText
    private lateinit var inputField: EditText
    private lateinit var micBtn: TextView
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var speakNext = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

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

    private fun setChip(chip: TextView, label: String, dot: Int) {
        val s = SpannableString("● $label")
        s.setSpan(ForegroundColorSpan(dot), 0, 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        chip.text = s
    }

    private fun chipView() = TextView(this).apply {
        textSize = 12f
        setTextColor(0xE6FFFFFF.toInt())
        setPadding(dp(12), dp(6), dp(12), dp(6))
        background = glass(20, top = 0x2A, bottom = 0x10)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            rightMargin = dp(8)
        }
    }

    private fun field(hint: String, value: String) = EditText(this).apply {
        this.hint = hint
        setText(value)
        setSingleLine(true)
        setTextColor(Color.WHITE)
        setHintTextColor(0x99FFFFFF.toInt())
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

    private fun bubble(text: String, mine: Boolean): TextView = TextView(this).apply {
        this.text = text
        textSize = 16f
        setTextColor(Color.WHITE)
        setTextIsSelectable(true)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        maxWidth = dp(300)
        background = if (mine) glass(22, tint = teal, top = 0x66, bottom = 0x30, stroke = 0x80) else glass(22)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = if (mine) Gravity.END else Gravity.START
            topMargin = dp(6)
            bottomMargin = dp(6)
        }
        alpha = 0f
        animate().alpha(1f).setDuration(220).start()
    }

    private fun addBubble(text: String, mine: Boolean): TextView {
        val b = bubble(text, mine)
        chat.addView(b)
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
        return b
    }

    private fun refreshStatus() {
        HubClient.load(this)
        val access = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")?.contains(packageName) == true
        setChip(notifChip, if (access) "Notificaciones activas" else "Sin acceso a notificaciones", if (access) green else amber)
        setChip(hubChip, "Conectando…", gray)
        HubClient.get("/ping") { r ->
            runOnUiThread {
                when {
                    r.ok -> setChip(hubChip, "Hub conectado", green)
                    r.code == 401 -> setChip(hubChip, "Contraseña incorrecta", amber)
                    else -> setChip(hubChip, "Hub sin conexión", red)
                }
            }
        }
    }

    private fun send(input: EditText) {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        val speak = speakNext          // solo hablar la respuesta si la petición fue por voz
        speakNext = false
        input.setText("")
        addBubble(text, true)
        val pending = addBubble("···", false)
        HubClient.post("/utterance", JSONObject().put("text", text).toString()) { r ->
            val reply = if (r.ok) runCatching { JSONObject(r.body).getString("reply") }.getOrDefault(r.body) else HubClient.explain(r)
            runOnUiThread {
                pending.text = reply
                if (speak) tts?.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "aurora")
                chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
            }
        }
    }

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
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) requestPermissions(wanted.toTypedArray(), 1)
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) tts?.language = Locale("es", "MX")
        }

        // Cabecera
        val title = TextView(this).apply {
            text = "Aurora"
            textSize = 30f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val gear = TextView(this).apply {
            text = "⚙"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = glass(22, top = 0x2A, bottom = 0x10)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title)
            addView(gear)
        }
        hubChip = chipView()
        notifChip = chipView()
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, dp(10))
            addView(hubChip)
            addView(notifChip)
        }

        // Ajustes (tarjeta de vidrio plegable)
        urlField = field("http://nombre-del-hub:8765", HubClient.base)
        tokenField = field("Contraseña del hub", HubClient.token)
        settings = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            background = glass(24)
            visibility = if (HubClient.token.isEmpty()) View.VISIBLE else View.GONE
            addView(TextView(context).apply { text = "Conexión con el hub"; textSize = 13f; setTextColor(0xCCFFFFFF.toInt()) })
            addView(urlField)
            addView(tokenField)
            addView(pill("Guardar y probar conexión", teal) {
                HubClient.save(this@MainActivity, urlField.text.toString().trim(), tokenField.text.toString().trim())
                refreshStatus()
            })
            addView(pill("Dar acceso a notificaciones", violet) {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            })
        }
        gear.setOnClickListener { settings.visibility = if (settings.visibility == View.VISIBLE) View.GONE else View.VISIBLE }

        // Conversación
        chat = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, dp(8)) }
        chatScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(chat)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Barra de entrada
        val input = EditText(this).apply {
            hint = "Escríbele a Aurora"
            setTextColor(Color.WHITE)
            setHintTextColor(0x99FFFFFF.toInt())
            textSize = 16f
            background = null
            maxLines = 4
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(dp(8), dp(10), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        inputField = input
        micBtn = TextView(this).apply {
            text = "🎤"
            textSize = 20f
            gravity = Gravity.CENTER
            background = glass(22, top = 0x2A, bottom = 0x10)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(6) }
            setOnClickListener { listen() }
        }
        val sendBtn = TextView(this).apply {
            text = "↑"
            textSize = 22f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(teal, violet)).apply { shape = GradientDrawable.OVAL }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener { send(input) }
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(6), dp(6), dp(6))
            background = glass(30, top = 0x30, bottom = 0x14, stroke = 0x66)
            addView(input)
            addView(micBtn)
            addView(sendBtn)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
            addView(header)
            addView(chips)
            addView(settings)
            addView(chatScroll)
            addView(bar)
        }

        val root = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0B1026.toInt(), 0xFF0F2A3D.toInt(), 0xFF1B1040.toInt()))
            addView(blob(teal, 340, -90, 40))
            addView(blob(violet, 380, 120, 260))
            addView(blob(pink, 300, -60, 520))
            addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(root)

        addBubble("Hola, soy Aurora. Puedo leer tus notificaciones, crear recordatorios y preparar respuestas. No envío nada sin que lo confirmes.", false)
    }

    /** Botón de micrófono: reconoce español (con el idioma sin conexión si está descargado) y envía lo dicho. */
    private fun listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            addBubble("Este teléfono no tiene reconocimiento de voz disponible.", false)
            return
        }
        recognizer?.destroy()
        micBtn.text = "…"
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle?) {}

            override fun onError(error: Int) {
                micBtn.text = "🎤"
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No te escuché, inténtalo de nuevo."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Falta el permiso del micrófono."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "El reconocimiento de voz necesita internet o el idioma descargado para usarlo sin conexión."
                    else -> "El reconocimiento de voz falló (código $error)."
                }
                addBubble(msg, false)
            }

            override fun onResults(results: Bundle?) {
                micBtn.text = "🎤"
                val said = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (said.isNullOrBlank()) return
                speakNext = true
                inputField.setText(said)
                send(inputField)
            }
        })
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            },
        )
    }

    override fun onDestroy() {
        recognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }
}
