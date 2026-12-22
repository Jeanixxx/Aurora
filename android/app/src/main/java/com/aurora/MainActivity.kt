package com.aurora

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

/**
 * Pantalla de Aurora: un lienzo claro de amanecer con una sola cosa viva, la aurora, que refleja lo que pasa
 * (reposo, escuchando, pensando, hablando). Aquí solo se pegan las piezas: ChatLog, Composer, WelcomeStage y ConnectionsPanel.
 */
class MainActivity : Activity() {
    companion object {
        // 0.24: Calendario, Recordatorios, Pendientes (con Tablero) y Notas viven en «Agenda», con su propia barra inferior
        private val TITLES = listOf("Modo coche", "Chat", "Hoy", "Agenda", "Lo que sé de ti")
        private const val CAR = 0
        private const val CHAT = 1
        private const val AGENDA = 3
        private val WINDOWS = mapOf(
            "car" to CAR, "chat" to CHAT, "today" to 2,
            "calendar" to AGENDA, "board" to AGENDA, "reminders" to AGENDA, "tasks" to AGENDA, "notes" to AGENDA, "compras" to AGENDA,
            "learned" to 4,
        )

        /** Viene del asistente del teléfono (botón de encendido sostenido): abrir el chat escuchando. */
        const val EXTRA_ASSIST = "aurora_assist"
        /** Texto de la pantalla que el señor tenía abierta al llamarla (solo si el teléfono lo comparte). */
        const val EXTRA_SCREEN = "aurora_screen"

        /** Verdadero mientras la pantalla está abierta (los recordatorios se leen en voz alta solo entonces o en modo coche). */
        @Volatile var visible = false
    }

    private lateinit var ui: Ui
    private lateinit var stage: WelcomeStage
    private lateinit var chat: ChatLog
    private lateinit var composer: Composer
    private lateinit var connections: ConnectionsPanel
    private lateinit var todayPage: TodayPage
    private lateinit var pager: Pager
    private lateinit var indicator: PageIndicator
    private lateinit var carPage: CarPage
    private lateinit var caption: TextView
    private lateinit var learned: ListPage
    private lateinit var agenda: AgendaPage
    private lateinit var root: FrameLayout
    private lateinit var confirm: ConfirmBar
    private lateinit var headerOrb: AuroraOrb
    private lateinit var subtitle: TextView

    private val earsLazy = lazy { AuroraEars(this) }
    private val ears by earsLazy
    private var rendered = 0 // cuántos mensajes de Conversation ya están pintados
    private var listening = false
    private var speaking = false
    private var pending = 0
    private val blobs = mutableListOf<View>()
    private val drift = mutableListOf<ValueAnimator>()
    /** Lo que se veía en pantalla al llamarla con el botón; viaja con el siguiente mensaje y se olvida. */
    private var screenText: String? = null

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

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
        carPage.render(CarVoiceService.running)
        stage.orb.state = state
        if (subtitle.text.toString() == label) return
        subtitle.animate().alpha(0f).setDuration(110).withEndAction {
            subtitle.text = label
            subtitle.animate().alpha(1f).setDuration(180).start()
        }.start()
    }

    private fun setLevel(v: Float) {
        headerOrb.level = v
        stage.orb.level = v
        composer.setLevel(v)
    }

    // ---------------------------------------------------------------- conversación

    /** Al primer mensaje la aurora grande se retira y aparece la pequeña en la cabecera. */
    private fun hideStage() {
        if (!stage.hide()) return
        headerOrb.alpha = 0f
        headerOrb.visibility = View.VISIBLE
        headerOrb.animate().alpha(1f).setDuration(320).start()
    }

    private fun say(text: String, ok: Boolean = false) {
        hideStage()
        chat.addAurora(text, ok)
    }

    /** [speak]: el mensaje vino de tu voz, así que la respuesta se pide corta y se lee en voz alta. */
    private fun send(text: String, speak: Boolean) {
        val said = text.trim()
        if (said.isEmpty()) return
        confirm.hide()
        hideStage()
        syncConversation()
        val msg = chat.addUser(said)
        Conversation.add(Conversation.Msg(true, said)); rendered = Conversation.total()
        val thinking = chat.addThinking()
        pending++
        refreshOrb()
        val body = JSONObject().put("text", said).put("voice", speak)
        screenText?.let { body.put("screen", it.take(3900)) }
        screenText = null
        // 0.25: la respuesta llega en vivo, frase por frase; la voz sigue leyendo la respuesta completa al cerrar
        var live: ChatLog.Live? = null
        ChatTurn.ask(body.toString(), onSentence = { sentence ->
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                chat.removeThinking(thinking)
                val l = live ?: chat.beginLive(announce = !speak).also { live = it }
                chat.appendLive(l, sentence)
            }
        }) { r, json -> finishReply(r, json, msg, thinking, speak) { live } }
    }

    /** El cierre de un turno: el mismo de siempre (marca, vibración, ventana, voz, botones Sí/No), con o sin respuesta en vivo. */
    private fun finishReply(r: Resp, json: JSONObject?, msg: ChatLog.UserMsg, thinking: ChatLog.Thinking, speak: Boolean, live: () -> ChatLog.Live?) {
        val reply = if (r.ok) json?.optString("reply")?.takeIf { it.isNotEmpty() } ?: r.body else HubClient.explain(r)
        val awaiting = json?.optBoolean("awaiting", false) == true
        val asksYesNo = json?.optBoolean("confirm", false) == true
        runOnUiThread {
            if (isDestroyed) {   // la pantalla se rehízo (modo oscuro): la nueva la pinta desde la conversación
                chat.removeThinking(thinking)   // su animación infinita retendría la pantalla vieja
                Conversation.add(Conversation.Msg(false, reply, r.ok))
                if (speak) AuroraVoice.say(reply)   // se dice, pero nunca se abre el micrófono de una pantalla muerta
                return@runOnUiThread
            }
            pending--
            chat.removeThinking(thinking)
            msg.mark.state = if (r.ok) MarkState.DONE else MarkState.FAILED
            msg.label.text = if (r.ok) "Entregado" else "No llegó"
            val l = live()
            if (l != null) chat.endLive(l, reply, r.ok) else chat.addAurora(reply, r.ok, announce = !speak)
            Haptics.play(this, if (!r.ok) Haptics.Kind.ALERT else if (asksYesNo) Haptics.Kind.ASK else Haptics.Kind.REPLY)
            val ui = UiCommand.parse(json)
            val show = json?.optString("show")?.takeIf { it.isNotEmpty() }
            // 0.24.1: si Aurora pregunta sí o no (p. ej. «¿lo borro?»), no se cambia de ventana: los botones están aquí
            if (show != null && !asksYesNo) showWindow(show, stay = json.optBoolean("stay", false), cmd = ui)
            else if (show != null || (ui != null && ui.ops.isNotEmpty())) { AgendaStore.refresh(); todayPage.refresh() }
            Conversation.add(Conversation.Msg(false, reply, r.ok)); rendered = Conversation.total()
            // 0.28: lo que se anotó en este turno, a la vista y con su día, con los datos ya al día
            ui?.ops?.takeIf { it.isNotEmpty() }?.let { ops ->
                AgendaStore.refresh {
                    if (!isDestroyed) chat.addReceipt(Receipt.lines(ops, AgendaStore.state, AgendaStore.today())) { line -> openReceipt(line) }
                }
            }
            if (speak) {
                // si Aurora pregunta «¿lo envío?», escucha la contestación sin que toques el micrófono
                AuroraVoice.say(reply) { if (awaiting && !listening && !isDestroyed && visible) listen() }
            }
            if (asksYesNo) confirm.show()
            refreshOrb()
        }
    }

    /** 0.28: tocar una tarjeta de lo anotado la abre en su pestaña de la Agenda. */
    private fun openReceipt(line: ReceiptLine) {
        val tab = when { line.key.startsWith("r") -> "reminders"; line.key.startsWith("n") -> "notes"; line.kind == "Compra" -> "compras"; else -> "tasks" }
        agenda.apply(null, tab)
        pager.goTo(AGENDA)
    }

    /**
     * Aurora habló de pendientes, recordatorios o notas, o cambió uno: se abre su ventana con la animación y, si no la tocas,
     * vuelve al chat. Lo decide el código: la ventana viene en «show», la vista y lo que cambió en «ui» (valores cerrados).
     * Guardas: no se mueve si estás escribiendo, en el modo coche (ventana 0, manejando), si acabas de tocar la pantalla o si
     * hay una hoja abierta; aun así los datos se ponen al día.
     */
    private fun showWindow(name: String, stay: Boolean = false, cmd: UiCommand? = null) {
        val index = WINDOWS[name] ?: return
        val arrived = System.currentTimeMillis()
        val ops = cmd?.ops.orEmpty()
        val inAgenda = index == AGENDA
        fun refresh(animate: Boolean) {
            when {
                inAgenda -> {
                    if (animate && pager.index == AGENDA) agenda.prepare(ops)
                    AgendaStore.refresh { if (animate && pager.index == AGENDA && !isDestroyed) agenda.play(ops) }
                }
                name == "today" -> todayPage.refresh()
                name == "learned" -> pager.postDelayed({ if (!isDestroyed) learned.refresh(play = animate) }, 420)
            }
            if (!inAgenda && ops.isNotEmpty()) AgendaStore.refresh()   // otras ventanas cambiaron: se ponen al día sin ruido
        }
        val busy = composer.hasDraft() || pager.index == CAR || agenda.sheetOpen()
        // pedida con «muéstrame…»: se abre y se queda (salvo si estás escribiendo o manejando)
        if (stay) {
            if (busy) { refresh(false); return }
            if (inAgenda) agenda.apply(cmd?.view, name)
            pager.goTo(index)
            refresh(true)
            return
        }
        // al cambiar algo: se asoma un momento, salvo que la acabes de tocar
        if (busy || arrived - pager.lastTouch < 1500 || arrived - agenda.lastTouch < 1500) { refresh(pager.index == index); return }
        if (inAgenda) agenda.apply(cmd?.view, name)
        pager.goTo(index)
        refresh(true)
        pager.postDelayed({
            if (!isDestroyed && pager.index == index && pager.lastTouch < arrived && agenda.lastTouch < arrived && !agenda.sheetOpen()) pager.goTo(CHAT)
        }, 5500)
    }

    private fun refreshPages() {
        todayPage.refresh()
        learned.refresh()
        AgendaStore.refresh()
    }

    private fun copyChat() {
        Notice.show(this, "Preparando el chat…")
        val app = applicationContext
        Thread {   // puede ser un archivo de 20 MB: leerlo en la pantalla la congelaría
            val said = ChatExport.copyAll(app)
            runOnUiThread { if (!isDestroyed) Notice.show(this, said) }
        }.start()
    }

    /** Pinta lo que el modo coche conversó mientras la pantalla no lo mostraba. */
    private fun syncConversation() {
        val total = Conversation.total()
        if (total <= rendered) return
        hideStage()
        for (m in Conversation.since(rendered)) {
            if (m.mine) chat.addUser(m.text).also { it.mark.state = MarkState.DONE; it.label.text = "Entregado" }
            else chat.addAurora(m.text, m.ok, animate = false)
        }
        rendered = total
    }

    // ---------------------------------------------------------------- construcción

    private fun blob(color: Int, size: Int, x: Int, y: Int): View = View(this).apply {
        background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = ui.dp(size / 2).toFloat()
            setColors(intArrayOf(Palette.alpha(color, Palette.glowAlpha), Palette.alpha(color, 0)))
        }
        layoutParams = FrameLayout.LayoutParams(ui.dp(size), ui.dp(size)).apply { leftMargin = ui.dp(x); topMargin = ui.dp(y) }
    }

    private fun header(): View {
        val title = TextView(this).apply {
            text = "Aurora"
            textSize = 30f
            typeface = ui.light
            setTextColor(Palette.ink)
            letterSpacing = 0.03f
        }
        subtitle = TextView(this).apply { text = "Lista"; textSize = 13f; setTextColor(Palette.mist) }
        headerOrb = AuroraOrb(this).apply {
            visibility = View.INVISIBLE
            // 0.28: tocar la esfera es hablarle (o dejar de escuchar), desde cualquier ventana
            contentDescription = "Hablarle a Aurora"
            setOnClickListener { if (pager.index != CHAT) pager.goTo(CHAT); listen() }
            layoutParams = LinearLayout.LayoutParams(ui.dp(56), ui.dp(56)).apply { rightMargin = ui.dp(6) }
        }
        val titleBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(subtitle)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(titleBox)
            addView(headerOrb)
            addView(connections.chip)
        }
    }

    /** 0.26: el tamaño de letra que elegiste en el panel («Tamaño de letra») se aplica a toda la pantalla. */
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(TextScale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HubClient.load(this)
        Haptics.load(this)
        Palette.follow(this)
        ui = Ui(this)
        window.paintBars()
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_CALENDAR)
            add(Manifest.permission.WRITE_CALENDAR)
        }.filter { !granted(it) }
        if (wanted.isNotEmpty()) requestPermissions(wanted.toTypedArray(), 1)
        AuroraVoice.init(this)
        AuroraVoice.onSpeaking = { on -> runOnUiThread { speaking = on; refreshOrb() } }

        connections = ConnectionsPanel(this, ui, onCopyChat = { copyChat() }) { refreshOrb() }
        chat = ChatLog(this, ui)
        stage = WelcomeStage(this, ui) { text, sendNow -> if (sendNow) send(text, false) else composer.prefill(text) }
        chat.column.addView(stage.view)
        stage.orb.setOnClickListener { listen() }   // 0.28: tocar la esfera grande también es hablarle
        stage.orb.contentDescription = "Hablarle a Aurora"
        composer = Composer(this, ui, onSend = { send(it, false) }, onMic = { listen() })

        todayPage = TodayPage(this, ui)
        learned = ListPage(this, ui, "Lo que sé de ti", "Lo que guardé o aprendí; tú decides qué se queda", "/learned",
            "Todavía no sé nada tuyo. Lo que me pidas recordar aparecerá aquí.", PageData::learned) { total ->
            Ask.show(this, LearnedText.confirmAll(total), "Borrar") {
                HubClient.request("DELETE", "/learned") { runOnUiThread { learned.refresh(play = true) } }
            }
        }
        // la agenda (0.24): una copia en el teléfono para verla y cambiarla sin conexión; las hojas se abren sobre toda la pantalla
        root = FrameLayout(this)
        AgendaStore.load(this)
        agenda = AgendaPage(this, ui, root)
        AgendaStore.onError = { msg -> if (!isDestroyed) agenda.say(msg) }
        AgendaStore.onQuestion = { q -> if (!isDestroyed) askAfterReconnect(q) }
        // 0.27: los mosaicos de Hoy abren su lugar en la Agenda
        todayPage.onOpen = { what ->
            agenda.apply(null, if (what == "compras") "compras" else "tasks")
            pager.goTo(AGENDA)
        }
        // lo que cambies en una (marcar hecho, mover) se refleja en todas
        // 0.26: Hoy sale de la misma agenda; lo que marques ahí ya se ve en las demás sin pedir nada más
        carPage = CarPage(this, ui) { connections.toggleCar() }
        caption = TextView(this).apply {
            textSize = 18f; typeface = ui.serif; gravity = Gravity.CENTER; setTextColor(Palette.ink); visibility = View.GONE
            setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(8))
            maxLines = 3
        }
        // en la Agenda el nombre bajo los puntos sobra: la Agenda ya dice en qué vista estás
        indicator = PageIndicator(this, ui, TITLES, quiet = setOf(AGENDA)) { pager.goTo(it) }
        // antes que la página del chat, que la contiene
        confirm = ConfirmBar(this, ui, onYes = { send("sí", false) }, onNo = { send("no", false) },
            onChange = { composer.prefill("") })   // lo que escribas reemplaza lo propuesto
        val chatPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(chat.scroll)
            addView(confirm.view)
            addView(composer.view)
        }
        pager = Pager(this, listOf(carPage.view, chatPage, todayPage.view, agenda.view, learned.view)) { i ->
            indicator.select(i)
            carPage.wake()
            agenda.onShown(i == AGENDA)   // 0.27: con Compras a la vista, la pantalla no se apaga
            if (i == CHAT) caption.visibility = View.GONE
            else (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(pager.windowToken, 0)
        }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        pager.onScroll = { carPage.wake() }   // la esfera del modo coche se pausa fuera de pantalla y despierta al asomarse
        // la línea que Aurora está diciendo se ve como subtítulo en cualquier ventana que no sea el chat (0.24.1: arriba,
        // así no empuja la barra de la Agenda)
        chat.onLine = { line ->
            caption.text = line.orEmpty()
            val show = line != null && pager.index != CHAT
            if (show && caption.visibility != View.VISIBLE && ValueAnimator.areAnimatorsEnabled()) { caption.alpha = 0f; caption.animate().alpha(1f).setDuration(200).start() }
            caption.visibility = if (show) View.VISIBLE else View.GONE
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(16))
            // 0.24.1: sin animar cada cambio de tamaño (el teclado o el subtítulo estiraban toda la pantalla)
            addView(header())
            addView(connections.panel)
            addView(indicator)
            addView(caption)
            addView(pager)
        }
        pager.goTo(CHAT, smooth = false)

        blobs.add(blob(Palette.mint, 340, -110, 30))
        blobs.add(blob(Palette.lilac, 380, 110, 230))
        blobs.add(blob(Palette.peach, 320, -70, 520))
        root.apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Palette.paper, Palette.dawn))
            blobs.forEach { addView(it) }
            addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(root)
        val assisted = isAssist(intent)
        // solo al abrir la app, no al girar la pantalla; si la llamaste con el botón, directo a escucharte
        if (savedInstanceState == null && !assisted) Splash(this, ui).play(root)
        if (savedInstanceState == null && assisted) answerAssist(intent)
        if (savedInstanceState == null) openShortcut(intent)
        QuickStart.publish(this)
    }

    /** 0.28: los atajos del ícono («Escríbele», «Compras»); «Háblale» va por answerAssist. */
    private fun openShortcut(i: Intent?) {
        when {
            i?.getBooleanExtra(QuickStart.EXTRA_TYPE, false) == true -> { pager.goTo(CHAT, smooth = false); composer.focusAndType() }
            i?.getStringExtra(QuickStart.EXTRA_OPEN) == "compras" -> { agenda.apply(null, "compras"); pager.goTo(AGENDA, smooth = false) }
        }
    }

    /**
     * Al volver la conexión, algo de lo que cambiaste sin red chocó con la PC: Aurora lo pregunta en el chat y se responde
     * como cualquier mensaje (escrito o por voz). En el modo coche, además, lo dice.
     */
    private fun askAfterReconnect(q: String) {
        syncConversation()
        say(q)
        Conversation.add(Conversation.Msg(false, q)); rendered = Conversation.total()
        Haptics.play(this, Haptics.Kind.ASK)
        if (CarVoiceService.running) AuroraVoice.say(q)
    }

    // ---------------------------------------------------------------- asistente del teléfono

    private fun isAssist(i: Intent?) = i != null && (i.action == Intent.ACTION_ASSIST || i.getBooleanExtra(EXTRA_ASSIST, false))

    /** Botón de encendido sostenido (o el gesto de asistente): chat al frente, vibración corta y micrófono abierto. */
    private fun answerAssist(i: Intent) {
        screenText = i.getStringExtra(EXTRA_SCREEN)?.trim()?.takeIf { it.isNotEmpty() }
        pager.goTo(CHAT, smooth = false)
        chat.column.postDelayed({ if (!isDestroyed && !listening) listen() }, 350)
    }

    /** Atrás cierra primero lo que esté abierto encima (una pregunta, una hoja, un arrastre); si no hay nada, lo normal. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (Ask.close()) return
        if (::agenda.isInitialized && agenda.back()) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (isAssist(intent)) answerAssist(intent) else openShortcut(intent)
    }

    // ---------------------------------------------------------------- voz

    private fun showListening(on: Boolean) {
        composer.setListening(on)
        setLevel(0f)
    }

    private fun stopListeningState() {
        listening = false
        showListening(false)
        refreshOrb()
    }

    /** Micrófono: usa el oído compartido (AuroraEars) y muestra barras de voz y lo que va entendiendo. */
    private fun listen() {
        if (listening) {
            ears.stop()
            return
        }
        if (!granted(Manifest.permission.RECORD_AUDIO)) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ConnectionsPanel.REQ_MIC)
            return
        }
        if (CarVoiceService.running) {
            say("El modo coche está usando el micrófono. Apágalo para hablar desde aquí.")
            return
        }
        if (Haptics.enabled) Haptics.play(this, Haptics.Kind.LISTEN) else composer.buzzMic()
        AuroraVoice.stop() // no escucharse a sí misma
        listening = true
        showListening(true)
        refreshOrb()
        ears.listen(object : AuroraEars.Callbacks {
            override fun onLevel(v: Float) { runOnUiThread { setLevel(v) } }
            override fun onPartial(t: String) { runOnUiThread { composer.setPartial(t) } }
            override fun onText(t: String?) {
                runOnUiThread {
                    stopListeningState()
                    if (t.isNullOrBlank()) say(AuroraEars.describe(SpeechRecognizer.ERROR_NO_MATCH)) else send(t, true)
                }
            }

            override fun onError(code: Int, message: String) {
                runOnUiThread {
                    stopListeningState()
                    if (AuroraEars.worthDialog(code)) startGoogleDialog() else say(message)
                }
            }
        })
    }

    /** Último recurso: la pantalla de voz de Google (la misma de «Hey Google»), sin barras propias. */
    private fun startGoogleDialog() {
        try {
            startActivityForResult(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX"),
                7,
            )
        } catch (e: Exception) {
            say("Este teléfono no tiene reconocimiento de voz. Instala o activa la app Google.")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            ConnectionsPanel.REQ_KEYWORD_FILE -> data?.data?.let { connections.onKeywordFile(it) }
            7 -> data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { send(it, true) }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        connections.onPermissionResult(requestCode, grantResults)
    }

    // ---------------------------------------------------------------- ciclo de vida

    override fun onResume() {
        super.onResume()
        visible = true
        if (::pager.isInitialized) agenda.onShown(pager.index == AGENDA)   // de vuelta en Compras: la pantalla otra vez no se apaga
        Conversation.onAdd = { chat.column.post { syncConversation() } } // diferido: send() actualiza `rendered` justo después de añadir
        syncConversation()
        refreshOrb()
        connections.refresh()
        refreshPages()
        chat.column.postDelayed({ connections.refreshVoice() }, 1500) // el motor de voz tarda un momento en listar sus voces
        // Los destellos de fondo se mueven muy despacio, como luz que se desplaza; se pausan fuera de pantalla.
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
                            b.translationX = ui.dp(44) * t * sign
                            b.translationY = ui.dp(36) * t * (if (i == 1) -1f else 1f)
                        }
                        start()
                    },
                )
            }
        }
    }

    override fun onPause() {
        agenda.onLeave()   // lo que esperaba su «Deshacer» se manda ya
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
        if (earsLazy.isInitialized()) ears.cancel()   // no crear un reconocedor solo para cancelarlo
        AuroraVoice.onSpeaking = null
        if (::chat.isInitialized) chat.stop()
        if (::agenda.isInitialized) agenda.dispose()
        if (::todayPage.isInitialized) todayPage.dispose()
        AgendaStore.onError = null
        AgendaStore.onQuestion = null
        super.onDestroy()
    }
}
