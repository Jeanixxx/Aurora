package com.aurora

import android.Manifest
import android.animation.LayoutTransition
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Todo lo que Aurora necesita para funcionar, en una sola tarjeta: una fila por servicio con su estado
 * (hub, notificaciones, calendario, micrófono, voz, palabra «Aurora», abrir apps con la pantalla apagada, Ábaco,
 * «Lo que sé de ti» y los conectores que informe el hub).
 */
class ConnectionsPanel(private val act: Activity, private val ui: Ui, private val onCopyChat: () -> Unit, private val onChanged: () -> Unit) {
    private class Row(val root: View, val dot: StatusDot, val status: TextView, val name: String)

    companion object {
        const val REQ_MIC = 2
        const val REQ_CAL = 3
        const val REQ_CALLS = 4
        const val REQ_KEYWORD_FILE = 8
    }

    private val extraRows = mutableListOf<Row>()
    private val deniedOnce = mutableSetOf<String>()

    private val countText = TextView(act).apply {
        text = ""   // se llena al comprobar (p. ej. «7 de 9»)
        textSize = 13f
        setTextColor(Palette.ink)
        setPadding(ui.dp(6), 0, 0, 0)
    }
    val chip = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ui.dp(12), ui.dp(9), ui.dp(14), ui.dp(9))
        minimumHeight = ui.dp(48)
        background = ui.fill(Palette.surface, 12, Palette.alpha(Palette.ink, 18))
        contentDescription = "Conexiones"
        addView(GlyphView(act).apply {
            glyph = Glyph.NETWORK
            tint = Palette.ink
            layoutParams = LinearLayout.LayoutParams(ui.dp(18), ui.dp(18))
        })
        addView(countText)
        setOnClickListener { toggle() }
    }

    // ---- formularios

    private val urlField = ui.field("http://nombre-del-hub:8765", HubClient.base)
    private val tokenField = ui.field("Contraseña del hub", HubClient.token).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD   // no a la vista de quien mire
    }
    private val keyField: EditText = ui.field("Opcional: clave de Picovoice (más preciso)", CarPrefs.accessKey(act)).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    private val carToggle = ui.button("Encender modo coche", Palette.mint, primary = true) { toggleCar() }
    private val briefPill: TextView = ui.button(briefLabel(), Palette.mint) {
        CarPrefs.setBriefing(act, !CarPrefs.briefing(act))
        briefPill.text = briefLabel()
    }

    private fun briefLabel() = if (CarPrefs.briefing(act)) "Resumen al subir: sí" else "Resumen al subir: no"

    private val hubForm = form(
        HubClient.token.isEmpty(),
        urlField, tokenField,
        ui.button("Guardar y probar conexión", Palette.mint, primary = true) {
            HubClient.save(act, urlField.text.toString(), tokenField.text.toString().trim())
            urlField.setText(HubClient.base)
            refresh()
        },
    )
    private val voiceForm = form(
        false,
        ui.button("Probar voz", Palette.mint) { AuroraVoice.sample() },
        ui.button("Siguiente voz", Palette.lilac) { AuroraVoice.next(); refreshVoice(); AuroraVoice.sample() },
        // 0.25: otro motor instalado, p. ej. el neuronal sin conexión de sherpa-onnx (después del último, el del teléfono)
        ui.button("Cambiar motor de voz", Palette.lilac) { AuroraVoice.nextEngine(); refreshVoice(); AuroraVoice.sample() },
        ui.button("Descargar más voces", Palette.rose) {
            runCatching { act.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
                .onFailure { act.startActivity(Intent(Settings.ACTION_SETTINGS)) }
        },
    )
    private val wakeForm = form(
        false,
        ui.button("Descargar la voz de la palabra (40 MB, gratis)", Palette.rose) { downloadWakeVoice() },
        keyField,
        ui.button("Elegir archivo de la palabra", Palette.lilac) {
            act.startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),
                REQ_KEYWORD_FILE,
            )
        },
        ui.button("Permitir llamadas y contactos", Palette.lilac) {
            askPermission("calls", arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE), REQ_CALLS)
        },
        briefPill,
        carToggle,
    )

    // 0.29: el oído propio (Silero VAD + Whisper) para escuchar sin internet
    private val earModeButton: TextView = ui.button(EarRoute.label(AuroraEars.mode(act)), Palette.lilac) {
        AuroraEars.setMode(act, EarRoute.next(AuroraEars.mode(act)))
        refreshEar()
    }
    private val earForm = form(
        false,
        ui.button("Descargar el oído sin internet (160 MB, mejor con Wi-Fi)", Palette.rose) { downloadEar() },
        earModeButton,
    )

    private fun form(visible: Boolean, vararg views: View) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        this.visibility = if (visible) View.VISIBLE else View.GONE
        views.forEach { addView(it) }
    }

    private fun toggleForm(f: View) { f.visibility = if (f.visibility == View.VISIBLE) View.GONE else View.VISIBLE }

    // ---- filas

    private val hubRow = row(Glyph.NETWORK, "Hub de Aurora") { toggleForm(hubForm) }
    private val notifRow = row(Glyph.BELL, "Notificaciones") { act.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    private val appsRow: Row = row(Glyph.BELL, "Apps que Aurora lee") { ReadApps.choose(act) { refresh() } }
    private val calRow = row(Glyph.CALENDAR, "Calendario") {
        askPermission("cal", arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), REQ_CAL)
    }
    private val micRow = row(Glyph.MIC, "Micrófono") { askPermission("mic", arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC) }
    private val voiceRow = row(Glyph.VOICE, "Voz de Aurora") {
        if (AuroraVoice.failed) AuroraVoice.retry()
        refreshVoice()
        toggleForm(voiceForm)
    }
    private val wakeRow = row(Glyph.MIC, "Palabra «Aurora»") { toggleForm(wakeForm) }
    private val earRow = row(Glyph.MIC, "Oído sin internet") { toggleForm(earForm); refreshEar() }
    private val overlayRow = row(Glyph.NETWORK, "Abrir apps con la pantalla apagada") {
        runCatching {
            act.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + act.packageName)))
        }
    }
    private val abacoRow = row(Glyph.NETWORK, "Ábaco (finanzas)") {
        act.packageManager.getLaunchIntentForPackage("mx.abaco.app")?.let { runCatching { act.startActivity(it) } }
    }
    // ---- 0.30: el timbre de ntfy (las órdenes llegan aunque Android duerma a Aurora)
    private val pushRow: Row = row(Glyph.BELL, "Avisos al instante (ntfy)") {
        if (!Timbre.hayDistribuidor(act)) {
            // la app ntfy es gratis y libre; Aurora solo abre su página en la tienda
            val tienda = listOf(Uri.parse("market://details?id=${TimbreElige.NTFY}"),
                Uri.parse("https://play.google.com/store/apps/details?id=${TimbreElige.NTFY}"))
            tienda.firstOrNull { runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, it)) }.isSuccess }
        } else {
            Timbre.asegurar(act)
            Timbre.reintentar(act)
            Notice.show(act, "Le pedí a ntfy la dirección del timbre")
        }
        pushRow.root.postDelayed({ refreshPush() }, 1500)
    }

    private fun refreshPush() {
        val (tono, texto) = Timbre.estado(act)
        setRow(pushRow, when (tono) { TimbreElige.Tono.ON -> DotState.ON; TimbreElige.Tono.WARN -> DotState.WARN; TimbreElige.Tono.OFF -> DotState.OFF }, texto)
    }

    // ---- 0.31: Shizuku para cambiar ajustes del teléfono (wifi, brillo, no molestar…)
    private val shizukuRow: Row = row(Glyph.NETWORK, "Ajustes del teléfono (Shizuku)") {
        when (ShizukuPuente.estado(act)) {
            AjustesTelefono.Estado.SIN_SHIZUKU -> listOf(Uri.parse("market://details?id=${ShizukuPuente.PAQUETE}"),
                Uri.parse("https://play.google.com/store/apps/details?id=${ShizukuPuente.PAQUETE}"))
                .firstOrNull { runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, it)) }.isSuccess }
            AjustesTelefono.Estado.APAGADO -> act.packageManager.getLaunchIntentForPackage(ShizukuPuente.PAQUETE)
                ?.let { runCatching { act.startActivity(it) } }
            AjustesTelefono.Estado.SIN_PERMISO -> ShizukuPuente.pedirPermiso { act.runOnUiThread { refreshShizuku() } }
            AjustesTelefono.Estado.LISTO -> Notice.show(act, "Shizuku ya está listo")
        }
    }

    private fun refreshShizuku() {
        val (tono, texto) = AjustesTelefono.texto(ShizukuPuente.estado(act))
        setRow(shizukuRow, if (tono == TimbreElige.Tono.ON) DotState.ON else DotState.WARN, texto)
    }

    // ---- «Lo que sé de ti»: lo aprendido, a la vista y borrable
    private val learnedBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
    private val learnedRow = row(Glyph.VOICE, "Lo que sé de ti") {
        toggleForm(learnedBox)
        if (learnedBox.visibility == View.VISIBLE) refreshLearned()
    }
    private val connectorRows = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

    // ---- asistente del teléfono: botón de encendido sostenido
    private val assistRow = row(Glyph.MIC, "Botón de encendido") {
        // la pantalla exacta cambia por marca; se prueba de la más directa a la más general
        val tries = listOf(
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent("android.settings.MANAGE_DEFAULT_APPS_SETTINGS"),
            Intent(Settings.ACTION_SETTINGS),
        )
        tries.firstOrNull { runCatching { act.startActivity(it) }.isSuccess }
    }

    // ---- 0.25: el botón «Aurora» de los ajustes rápidos (no es una conexión: sin punto de estado ni cuenta)
    private val tileRow: Row = row(Glyph.MIC, "Botón en ajustes rápidos") { askTile() }
        .also { it.dot.visibility = View.GONE; it.status.text = "Abre Aurora escuchando desde el panel de arriba" }

    private fun askTile() {
        if (android.os.Build.VERSION.SDK_INT < 33) { tileRow.status.text = "Edita los ajustes rápidos y arrastra Aurora"; return }
        val bar = act.getSystemService(android.app.StatusBarManager::class.java) ?: return
        bar.requestAddTileService(
            android.content.ComponentName(act, AuroraTile::class.java), "Aurora",
            android.graphics.drawable.Icon.createWithResource(act, R.drawable.ic_tile), act.mainExecutor,
        ) { result ->
            tileRow.status.text = when (result) {
                android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "Listo: baja el panel de arriba y toca Aurora"
                android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "No se agregó. Toca para intentarlo otra vez"
                else -> "Agrégalo a mano: edita los ajustes rápidos y arrastra Aurora"
            }
        }
    }

    // ---- apariencia y vibración: acciones, no conexiones (sin punto de estado ni cuenta)
    private val lookRow: Row = row(Glyph.VOICE, "Apariencia") {
        Look.set(act, !Look.aurora(act))
        act.recreate()   // la paleta se elige al construir la pantalla
    }.also { it.dot.visibility = View.GONE }
    // 0.26: letra más grande en toda la app (Normal, Grande, Muy grande); se aplica al rehacer la pantalla
    private val textRow: Row = row(Glyph.VOICE, "Tamaño de letra") {
        TextScale.set(act, (TextScale.level(act) + 1) % TextScale.LEVELS.size)
        act.recreate()
    }.also { it.dot.visibility = View.GONE }
    // 0.26: Eureka solo recibe ideas si Aurora se compiló con su huella; aquí se ve si falta y se copia para ponerla en GitHub
    private val eurekaRow: Row = row(Glyph.NETWORK, "Eureka (ideas)") { copyEurekaPrint() }
    private val hapticsRow: Row = row(Glyph.BELL, "Vibración") {
        Haptics.set(act, !Haptics.enabled)
        Haptics.play(act, Haptics.Kind.REPLY)
        paintToggles()
    }.also { it.dot.visibility = View.GONE }

    private fun paintToggles() {
        lookRow.status.text = if (Look.aurora(act)) "Aurora boreal (siempre de noche). Toca para seguir al teléfono" else "Como el teléfono. Toca para la noche boreal"
        val level = TextScale.level(act)
        textRow.status.text = "${TextScale.LEVELS[level].first}. Toca para " + TextScale.LEVELS[(level + 1) % TextScale.LEVELS.size].first.lowercase()
        hapticsRow.status.text = if (Haptics.enabled) "Vibra al escuchar, responder y preguntar. Toca para apagarla" else "Apagada. Toca para encenderla"
    }

    // ---- contactos prioritarios de WhatsApp: Aurora avisa en voz alta cuando escriben
    private val priorityBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
    private val priorityField = ui.field("Nombre como sale en WhatsApp", "")
    private val priorityRow: Row = row(Glyph.BELL, "Contactos prioritarios") {
        toggleForm(priorityBox)
        if (priorityBox.visibility == View.VISIBLE) refreshPriority()
    }.also { it.dot.visibility = View.GONE }

    private fun refreshPriority() {
        if (HubClient.token.isEmpty()) { priorityRow.status.text = "Falta la contraseña del hub"; return }
        HubClient.get("/contacts/priority") { r ->
            val names = if (r.ok) runCatching {
                val a = org.json.JSONObject(r.body).getJSONArray("items")
                (0 until a.length()).map { a.optString(it) }
            }.getOrNull().orEmpty() else emptyList()
            act.runOnUiThread {
                priorityRow.status.text = when {
                    !r.ok -> "No pude leerlos. ¿Está encendido el hub?"
                    names.isEmpty() -> "Nadie todavía. Toca para agregar"
                    else -> names.joinToString(", ")
                }
                priorityBox.removeAllViews()
                names.forEach { name ->
                    priorityBox.addView(LinearLayout(act).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        addView(TextView(act).apply {
                            text = name; textSize = 15f; setTextColor(Palette.ink)
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        })
                        addView(ui.button("Quitar", Palette.rose, inRow = true) { changePriority("/contacts/priority/remove", name) }
                            .apply { contentDescription = "Quitar a $name de prioritarios" })
                    })
                }
                priorityBox.addView(priorityField)
                priorityBox.addView(ui.button("Agregar", Palette.mint, primary = true) {
                    val name = priorityField.text.toString().trim()
                    if (name.length >= 2) { priorityField.setText(""); changePriority("/contacts/priority", name) }
                })
            }
        }
    }

    private fun changePriority(path: String, name: String) {
        HubClient.post(path, org.json.JSONObject().put("name", name).toString()) { r ->
            act.runOnUiThread {
                if (r.ok) refreshPriority()
                else Notice.show(act, "No pude guardarlo. ¿Está encendido el hub?")
            }
        }
    }
    // una acción, no una conexión: no cuenta en «N de M» ni lleva punto de estado
    private val chatRow = row(Glyph.SEND, "Copiar todo el chat") { onCopyChat() }.also {
        it.dot.visibility = View.GONE
        it.status.text = "Toda la conversación, completa"
    }
    // el chat se guarda solo en este teléfono; aquí se borra (lo que sabe el hub se borra en «Lo que sé de ti»)
    private val clearChatRow = row(Glyph.STOP, "Borrar el chat guardado") {
        Ask.show(act, "¿Borro todo el chat guardado en este teléfono? No se puede deshacer. Lo que Aurora sabe de ti no cambia.", "Borrar") {
            ChatArchive.clear()
            Notice.show(act, "Borré el chat guardado.")
        }
    }.also {
        it.dot.visibility = View.GONE
        it.status.text = "Solo en este teléfono"
    }

    private fun allRows() = listOf(hubRow, notifRow, appsRow, calRow, micRow, voiceRow, wakeRow, overlayRow, abacoRow, learnedRow, pushRow, shizukuRow) + extraRows

    private fun row(glyph: Glyph, name: String, onClick: () -> Unit): Row {
        val tile = GlyphView(act).apply {
            this.glyph = glyph
            tint = Palette.ink
            setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
            background = ui.fill(Palette.alpha(Palette.lilac, 40), 12)
            layoutParams = LinearLayout.LayoutParams(ui.dp(40), ui.dp(40))
        }
        val nameTv = TextView(act).apply { text = name; textSize = 15f; setTextColor(Palette.ink); typeface = ui.medium }
        val status = TextView(act).apply { textSize = 12f; setTextColor(Palette.mist) }
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(nameTv)
            addView(status)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = ui.dp(12) }
        }
        val dot = StatusDot(act).apply { layoutParams = LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)) }
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(2), ui.dp(8), ui.dp(2), ui.dp(8))
            contentDescription = name
            addView(tile)
            addView(col)
            addView(dot)
            setOnClickListener { onClick() }
        }
        return Row(root, dot, status, name)
    }

    private fun setRow(row: Row, s: DotState, text: String) {
        row.dot.state = s
        row.status.text = text
        row.root.contentDescription = "${row.name}. $text"   // la descripción de la fila tapa a sus hijos: debe incluir el estado
        row.status.setTextColor(
            when (s) {
                DotState.WARN -> Palette.warnText
                DotState.OFF -> Palette.badText
                else -> Palette.mist
            },
        )
        countText.text = "${allRows().count { it.dot.state == DotState.ON }} de ${allRows().size}"
        chip.contentDescription = "Conexiones: ${countText.text} activas"
    }

    private fun granted(p: String) = act.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    // ---- el panel

    private val inner = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(10))
        layoutTransition = LayoutTransition().apply {
            enableTransitionType(LayoutTransition.CHANGING)
            setDuration(220)
        }
        addView(TextView(act).apply { text = "Conexiones"; textSize = 14f; setTextColor(Palette.mist); setPadding(ui.dp(2), 0, 0, ui.dp(4)) })
        addView(hubRow.root); addView(hubForm)
        addView(notifRow.root)
        addView(appsRow.root)
        addView(calRow.root)
        addView(micRow.root)
        addView(voiceRow.root); addView(voiceForm)
        addView(wakeRow.root); addView(wakeForm)
        addView(earRow.root); addView(earForm)
        addView(overlayRow.root)
        addView(abacoRow.root)
        addView(eurekaRow.root)
        addView(pushRow.root)
        addView(shizukuRow.root)
        addView(learnedRow.root); addView(learnedBox)
        addView(chatRow.root)
        addView(clearChatRow.root)
        addView(connectorRows)
        addView(assistRow.root)
        addView(tileRow.root)
        addView(priorityRow.root); addView(priorityBox)
        addView(lookRow.root)
        addView(textRow.root)
        addView(hapticsRow.root)
    }
    val panel = CappedScrollView(act, (act.resources.displayMetrics.heightPixels * 0.6f).toInt()).apply {
        isVerticalScrollBarEnabled = false
        addView(inner)
        background = ui.card(16)
        ui.lift(this)
        visibility = if (HubClient.token.isEmpty()) View.VISIBLE else View.GONE
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(10) }
    }

    fun toggle() {
        val show = panel.visibility != View.VISIBLE
        panel.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        allRows().forEachIndexed { i, r ->
            r.root.alpha = 0f
            r.root.translationY = ui.dp(10).toFloat()
            r.root.animate().alpha(1f).translationY(0f).setStartDelay(minOf(i, 10) * 28L).setDuration(260).setInterpolator(Motion.ease)
                .withEndAction { r.root.animate().setStartDelay(0) }.start()
        }
    }

    // ---- estado

    /** Conectores del hub (Notion, Google…): una fila por cada uno, con el estado que informa el hub. */
    private fun loadConnectors() {
        HubClient.get("/connectors") { r ->
            if (!r.ok) return@get
            val list = runCatching { org.json.JSONArray(r.body) }.getOrNull() ?: return@get
            act.runOnUiThread {
                clearConnectors()
                for (i in 0 until list.length()) {
                    val o = list.optJSONObject(i) ?: continue   // un dato raro del hub se salta, no cierra la app
                    val row = row(Glyph.NETWORK, o.optString("name")) {}
                    connectorRows.addView(row.root)
                    extraRows.add(row)
                    val state = when (o.optString("state")) { "on" -> DotState.ON; "warn" -> DotState.WARN; else -> DotState.OFF }
                    setRow(row, state, o.optString("detail"))
                    row.root.alpha = 0f
                    row.root.translationY = ui.dp(10).toFloat()
                    row.root.animate().alpha(1f).translationY(0f).setStartDelay(minOf(i, 10) * 28L).setDuration(260).setInterpolator(Motion.ease)
                        .withEndAction { row.root.animate().setStartDelay(0) }.start()
                }
            }
        }
    }

    private fun clearConnectors() { connectorRows.removeAllViews(); extraRows.clear() }

    fun refresh() {
        HubClient.load(act)
        val access = Settings.Secure.getString(act.contentResolver, "enabled_notification_listeners")?.contains(act.packageName) == true
        setRow(notifRow, if (access) DotState.ON else DotState.WARN, if (access) "Lee WhatsApp y tus demás apps" else "Falta el acceso. Tócalo para darlo")
        setRow(appsRow, DotState.ON, ReadApps.summary(act))
        val cal = granted(Manifest.permission.READ_CALENDAR) && granted(Manifest.permission.WRITE_CALENDAR)
        setRow(calRow, if (cal) DotState.ON else DotState.WARN, if (cal) "Agenda citas en tu teléfono" else "Falta el permiso. Tócalo para darlo")
        val mic = granted(Manifest.permission.RECORD_AUDIO)
        setRow(micRow, if (mic) DotState.ON else DotState.WARN, if (mic) "Te escucha cuando le hablas" else "Falta el permiso. Tócalo para darlo")
        val assistant = listOf("assistant", "voice_interaction_service")
            .any { Settings.Secure.getString(act.contentResolver, it)?.startsWith(act.packageName + "/") == true }
        setRow(assistRow, if (assistant) DotState.ON else DotState.WARN,
            if (assistant) "Aurora es tu asistente: mantén el botón de encendido para llamarla"
            else "Elige a Aurora como «Asistente digital» y activa mantener el botón de encendido")
        paintToggles()
        if (priorityBox.visibility == View.VISIBLE) refreshPriority()
        refreshWake()
        refreshEar()
        refreshVoice()
        refreshAbaco()
        refreshEureka()
        refreshPush()
        refreshShizuku()
        if (HubClient.token.isNotEmpty()) refreshLearned()
        val overlay = android.provider.Settings.canDrawOverlays(act)
        setRow(overlayRow, if (overlay) DotState.ON else DotState.WARN,
            if (overlay) "Puede abrir Maps, Spotify o llamar aunque la pantalla esté apagada" else "Falta el permiso «Mostrar sobre otras apps». Tócalo para darlo")
        if (HubClient.token.isEmpty()) {
            clearConnectors()
            setRow(hubRow, DotState.WARN, "Falta la contraseña. Tócalo para escribirla")
            return
        }
        setRow(hubRow, DotState.CHECKING, "Conectando…")
        HubClient.get("/ping") { r ->
            act.runOnUiThread {
                val host = Uri.parse(HubClient.base).host ?: HubClient.base
                when {
                    r.ok -> { setRow(hubRow, DotState.ON, "Conectada a $host"); loadConnectors() }
                    r.code == 401 -> setRow(hubRow, DotState.WARN, "Contraseña incorrecta")
                    r.code == 429 -> setRow(hubRow, DotState.WARN, HubClient.explain(r))
                    r.code == -1 -> { setRow(hubRow, DotState.WARN, r.body); clearConnectors() }   // dirección no permitida: decir por qué
                    else -> { setRow(hubRow, DotState.OFF, "Sin conexión con $host"); clearConnectors() }
                }
            }
        }
    }

    /** Estado de la voz. Si el motor aún se está preparando, vuelve a mirar en vez de dar una falsa alarma. */
    fun refreshVoice(attempt: Int = 0) {
        val list = AuroraVoice.voices()
        if (AuroraVoice.failed) { setRow(voiceRow, DotState.WARN, "El motor de voz del teléfono no arrancó. Toca para reintentar"); return }
        val engine = AuroraVoice.engineLabel()?.let { "$it · " }.orEmpty()
        when (VoiceStatus.kind(AuroraVoice.isReady, list.size, AuroraVoice.spanishWorks())) {
            VoiceStatus.Kind.LISTED -> {
                val i = list.indexOfFirst { it.name == AuroraVoice.chosenName() }.coerceAtLeast(0)
                setRow(voiceRow, DotState.ON, "${engine}Voz ${i + 1} de ${list.size} (${list[i].lang}). Gratis")
            }
            VoiceStatus.Kind.SYSTEM_SPANISH -> setRow(voiceRow, DotState.ON, "${engine}Voz del sistema en español. Gratis")
            VoiceStatus.Kind.PREPARING -> {
                setRow(voiceRow, DotState.CHECKING, "Preparando la voz…")
                if (attempt < 10) panel.postDelayed({ refreshVoice(attempt + 1) }, 1000)
                else setRow(voiceRow, DotState.WARN, "El motor de voz no respondió. Revisa Ajustes de voz")
            }
            VoiceStatus.Kind.MISSING -> setRow(voiceRow, DotState.WARN, "Sin voz en español. Descarga una en Ajustes de voz")
        }
    }

    /** Pide al hub todo lo que Aurora sabe de ti y lo dibuja: una fila por cosa, con «Olvidar», y «Olvidar todo» al final. */
    fun refreshLearned() {
        if (HubClient.token.isEmpty()) { setRow(learnedRow, DotState.WARN, "Falta la contraseña del hub"); return }
        HubClient.get("/learned") { r ->
            act.runOnUiThread {
                if (!r.ok) { setRow(learnedRow, DotState.WARN, LearnedText.status(0, serverReachable = false)); return@runOnUiThread }
                val o = runCatching { org.json.JSONObject(r.body) }.getOrNull() ?: return@runOnUiThread
                val facts = o.optJSONArray("facts") ?: org.json.JSONArray()
                val habits = o.optJSONArray("habits") ?: org.json.JSONArray()
                val total = facts.length() + habits.length()
                setRow(learnedRow, if (total == 0) DotState.CHECKING else DotState.ON, LearnedText.status(total))
                learnedBox.removeAllViews()
                if (total == 0) learnedBox.addView(TextView(act).apply {
                    text = LearnedText.EMPTY; textSize = 13f; setTextColor(Palette.mist); setPadding(ui.dp(4), ui.dp(6), ui.dp(4), ui.dp(10))
                })
                fun item(label: String, path: String) = learnedBox.addView(LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
                    addView(TextView(act).apply {
                        text = label; textSize = 14f; setTextColor(Palette.ink)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    addView(ui.button("Olvidar", Palette.rose, inRow = true) {
                        Ask.show(act, "¿Olvido «${label.take(80)}»?", "Olvidar") {
                            HubClient.request("DELETE", path) { act.runOnUiThread { refreshLearned() } }
                        }
                    }.apply { contentDescription = "Olvidar: $label" })
                })
                // un dato con otra forma (hub más nuevo o más viejo) se salta en vez de cerrar la app
                for (i in 0 until facts.length()) facts.optJSONObject(i)?.takeIf { it.has("id") && it.has("text") }
                    ?.let { item(it.optString("text"), "/learned/facts/${it.optInt("id")}") }
                for (i in 0 until habits.length()) habits.optJSONObject(i)?.takeIf { it.has("id") && it.has("label") }
                    ?.let { item(it.optString("label"), "/learned/habits/${it.optInt("id")}") }
                if (total > 0) learnedBox.addView(ui.button("Olvidar todo", Palette.rose) {
                    Ask.show(act, LearnedText.confirmAll(total), "Borrar") {
                        HubClient.request("DELETE", "/learned") { act.runOnUiThread { refreshLearned() } }
                    }
                })
            }
        }
    }

    /** Estado de Eureka: instalada, y si Aurora trae su huella (sin ella no le manda ideas). */
    private fun refreshEureka() {
        when (EurekaIdentity.provider(act)) {
            EurekaIdentity.Verdict.TRUSTED -> setRow(eurekaRow, DotState.ON, "Conectada. Aurora puede guardar ideas en su bandeja")
            EurekaIdentity.Verdict.NOT_EUREKA -> setRow(eurekaRow, DotState.OFF, "Eureka no está instalada, o su firma no es la que Aurora espera")
            EurekaIdentity.Verdict.NO_FINGERPRINT -> setRow(eurekaRow, DotState.WARN, "Falta su huella en Aurora. Toca para copiarla")
        }
    }

    private fun copyEurekaPrint() {
        val print = EurekaIdentity.installedFingerprint(act)
        if (print == null) { Notice.show(act, "Eureka no está instalada en este teléfono"); return }
        val clip = act.getSystemService(android.content.ClipboardManager::class.java)
        clip?.setPrimaryClip(android.content.ClipData.newPlainText("Huella de Eureka", print))
        Notice.show(act, "Huella de Eureka copiada. Pásasela a Claude para ponerla en GitHub")
    }

    /** Estado de la conexión con Ábaco: solo lee el estado de su ventanilla, no los datos. */
    private fun refreshAbaco() {
        Thread {
            val (ok, detail) = AbacoReader.read(act)
            val (tone, text) = AbacoSnapshot.status(ok, detail)
            act.runOnUiThread {
                setRow(abacoRow, when (tone) { AbacoSnapshot.Tone.ON -> DotState.ON; AbacoSnapshot.Tone.WARN -> DotState.WARN; AbacoSnapshot.Tone.OFF -> DotState.OFF }, text)
            }
        }.start()
    }

    /** Estado de la palabra «Aurora» (modo coche). */
    fun refreshWake() {
        val err = CarPrefs.lastError(act)
        val missing = CarPrefs.missing(act)
        when {
            CarVoiceService.running -> setRow(wakeRow, DotState.ON,
                if (WakeEngines.usingPicovoice(act)) "Escuchando «Aurora» (Picovoice)" else "Escuchando «Aurora» (Vosk, sin cuenta)")
            err.isNotEmpty() -> setRow(wakeRow, DotState.WARN, err)
            missing != null -> setRow(wakeRow, DotState.WARN, missing)
            else -> setRow(wakeRow, DotState.WARN, "Apagada. Tócala para encenderla")
        }
        carToggle.text = if (CarVoiceService.running) "Apagar modo coche" else "Encender modo coche"
    }

    /** 0.29: estado del oído propio: descargado o no, avance de la descarga y qué oído se usa. */
    private fun refreshEar() {
        earModeButton.text = "Usar: " + EarRoute.label(AuroraEars.mode(act))
        when {
            OwnEarModel.downloading -> setRow(earRow, DotState.CHECKING, "Descargando… ${OwnEarModel.progress} %")
            OwnEarModel.progress == -2 -> setRow(earRow, DotState.WARN, OwnEarModel.lastError)
            OwnEarModel.ready(act) -> setRow(earRow, DotState.ON, when (AuroraEars.mode(act)) {
                EarMode.AUTO -> "Listo: sin internet te entiende Whisper, en el teléfono"
                EarMode.OWN -> "Listo: siempre te entiende Whisper, en el teléfono"
                EarMode.GOOGLE -> "Descargado, pero elegiste siempre Google"
            })
            else -> setRow(earRow, DotState.WARN, "Sin descargar: sin internet se usa el del teléfono")
        }
    }

    private fun downloadEar() {
        if (OwnEarModel.ready(act) || OwnEarModel.downloading) { refreshEar(); return }
        OwnEarModel.download(act.applicationContext)
        fun tick() {
            act.runOnUiThread {
                refreshEar()
                if (OwnEarModel.downloading) earRow.root.postDelayed({ tick() }, 700)
            }
        }
        tick()
    }

    /** Baja el modelo de Vosk y refresca el estado mientras avanza. */
    private fun downloadWakeVoice() {
        if (VoskModel.ready(act) || VoskModel.downloading) { refreshWake(); return }
        CarPrefs.setLastError(act, "")
        VoskModel.download(act.applicationContext)
        fun tick() {
            act.runOnUiThread {
                if (VoskModel.progress == -2) CarPrefs.setLastError(act, VoskModel.lastError)
                else if (VoskModel.ready(act)) CarPrefs.setLastError(act, "")
                refreshWake()
                if (VoskModel.downloading) carToggle.postDelayed({ tick() }, 700)
            }
        }
        tick()
    }

    fun toggleCar() {
        if (CarVoiceService.running) {
            CarVoiceService.stop(act)
            carToggle.postDelayed({ refreshWake(); onChanged() }, 500)
            return
        }
        CarPrefs.setAccessKey(act, keyField.text.toString())
        val missing = CarPrefs.missing(act)
        if (missing != null) { CarPrefs.setLastError(act, missing); refreshWake(); return }
        if (!granted(Manifest.permission.RECORD_AUDIO)) { act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC); return }
        CarPrefs.setLastError(act, "")
        CarVoiceService.start(act)
        act.startActivity(Intent(act, CarActivity::class.java))
        carToggle.postDelayed({ refreshWake(); refresh(); onChanged() }, 900)
    }

    // ---- permisos y archivos

    private fun askPermission(key: String, perms: Array<String>, code: Int) {
        if (perms.all { granted(it) }) return
        if (key in deniedOnce) act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${act.packageName}")))
        else act.requestPermissions(perms, code)
    }

    fun onPermissionResult(code: Int, grants: IntArray) {
        if (grants.any { it != PackageManager.PERMISSION_GRANTED }) {
            when (code) { REQ_MIC -> deniedOnce.add("mic"); REQ_CAL -> deniedOnce.add("cal"); REQ_CALLS -> deniedOnce.add("calls") }
        }
        refresh()
    }

    /** El usuario eligió su archivo `.ppn` de Picovoice. */
    fun onKeywordFile(uri: Uri) {
        runCatching {
            act.contentResolver.openInputStream(uri)?.use { i -> AtomicWrite.file(CarPrefs.keywordFile(act)) { o -> i.copyTo(o) } }
        }.onFailure { CarPrefs.setLastError(act, "No pude leer el archivo de la palabra") }
        CarPrefs.setAccessKey(act, keyField.text.toString())
        if (CarPrefs.hasKeyword(act)) CarPrefs.setLastError(act, "")
        refreshWake()
    }
}
