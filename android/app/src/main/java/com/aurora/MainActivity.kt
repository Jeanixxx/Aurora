package com.aurora

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import org.json.JSONObject

/**
 * La pantalla de Aurora. 0.32: un WebView que dibuja la interfaz que viene dentro de la app (assets/interfaz) y no abre nada de internet.
 * Aquí se pegan las piezas: [Puente] (lo que la interfaz pide), [Charla] (oír y hablar), [Conexiones] y [Hoy].
 */
class MainActivity : Activity() {
    companion object {
        /** Viene del asistente del teléfono (botón de encendido sostenido): abrir escuchando. */
        const val EXTRA_ASSIST = "aurora_assist"
        /** Texto de la pantalla que el señor tenía abierta al llamarla (solo si el teléfono lo comparte). */
        const val EXTRA_SCREEN = "aurora_screen"

        /** Verdadero mientras la pantalla está abierta (los recordatorios se leen en voz alta solo entonces o en modo coche). */
        @Volatile var visible = false
        /** 0.35: avisa a la pantalla, si está a la vista, que Aurora agendó una cita ([Ordenes]). */
        @Volatile var citasNuevas: (() -> Unit)? = null
        private var salio = -10_000L
        /** 0.33: ¿Aurora está a la vista, o lo estaba hace un instante (otra pantalla se le acaba de poner encima)? */
        fun recien() = visible || android.os.SystemClock.elapsedRealtime() - salio < 1500

        private const val ORIGEN = "https://appassets.androidplatform.net/interfaz/"
        private const val WEBVIEW_MINIMO = 111   // la interfaz usa funciones de 2023 en adelante
        private val NOCHE = Color.rgb(20, 17, 31)
        private val DIA = Color.rgb(251, 248, 255)
        private val TIPOS = mapOf("html" to "text/html", "js" to "text/javascript", "css" to "text/css", "woff2" to "font/woff2")
    }

    lateinit var web: WebView
        private set
    val espera = Handler(Looper.getMainLooper())
    val puente by lazy { Puente(this) }
    val charla by lazy { Charla(this) }
    val conexiones by lazy { Conexiones(this) }
    val hoy by lazy { Hoy(this) }
    private lateinit var raiz: FrameLayout

    /** Lo que ocupan la barra de estado y la de gestos, en píxeles de la interfaz: arriba,abajo. */
    @Volatile var margenes = "24,0"
        private set
    /** A dónde ir al abrir: hablar, escribir o compras (los atajos del ícono y el botón de encendido). Se usa una vez. */
    @Volatile var ir = ""
    private var icono: ImageView? = null

    private val agendaCambio: () -> Unit = { puente.agendaCambio() }

    // ---------------------------------------------------------------- construcción

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HubClient.load(this)
        Haptics.load(this)
        AgendaStore.load(this)
        raiz = FrameLayout(this)
        setContentView(raiz)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        barras()
        if (savedInstanceState == null) destino(intent)
        if (!webViewAlDia()) return
        raiz.setOnApplyWindowInsetsListener { v, i ->
            acomoda(v, i)
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= 30) WindowInsets.CONSUMED else i.consumeSystemWindowInsets()
        }
        crearWeb()
        tapa()

        val faltan = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            add(Manifest.permission.RECORD_AUDIO); add(Manifest.permission.READ_CALENDAR); add(Manifest.permission.WRITE_CALENDAR)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (faltan.isNotEmpty()) requestPermissions(faltan.toTypedArray(), 1)
        AuroraVoice.init(this)
        AuroraVoice.onSpeaking = { si -> if (si) charla.hablaElla(); decir("habla", si) }
        AgendaStore.listen(agendaCambio)
        AgendaStore.onError = { decir("aviso", it) }
        AgendaStore.onQuestion = { charla.pregunta(it) }
        QuickStart.publish(this)
    }

    /** El mismo ícono con que arranca Android, encima del WebView mientras pinta su primer cuadro: así no se ve un hueco oscuro. */
    private fun tapa() {
        val lado = (288 * resources.displayMetrics.density).toInt()
        icono = ImageView(this).apply { setImageResource(R.drawable.entrada) }
        raiz.addView(icono, FrameLayout.LayoutParams(lado, lado, Gravity.CENTER))
        raiz.postDelayed({ destapa() }, 6000)   // si algo fallara, no se queda puesto
    }

    /** La interfaz ya puso la esfera en el mismo lugar: en cuanto está pintado, se quita el ícono y empieza la película. */
    fun destapa() {
        val v = icono ?: return
        icono = null
        if (isDestroyed) return   // Android rehízo o cerró la ventana a medio arranque: a un WebView destruido no se le puede pedir nada
        var hecho = false
        val quita = {
            if (!hecho) {
                hecho = true
                v.animate().alpha(0f).setDuration(140).withEndAction { raiz.removeView(v) }.start()
                js("window.empieza && empieza()")
            }
        }
        web.postVisualStateCallback(0, object : WebView.VisualStateCallback() { override fun onComplete(id: Long) = quita() })
        raiz.postDelayed(quita, 900)
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun crearWeb() {
        web = WebView(this).apply {
            setBackgroundColor(NOCHE)   // la entrada siempre es de noche
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                textZoom = TextScale.percent(this@MainActivity)
                allowFileAccess = false
                allowContentAccess = false
                setSupportZoom(false)
            }
            webViewClient = object : WebViewClient() {
                /** Solo lo que viene en la app; cualquier otra dirección recibe vacío y nunca sale a internet. */
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse = archivo(request.url)
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

                /** Si el sistema cierra el motor del WebView para liberar memoria, se arma otro: la agenda ya está guardada. */
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    raiz.removeView(view); view.destroy(); crearWeb(); return true
                }
            }
            addJavascriptInterface(puente, "Nativo")
        }
        raiz.addView(web, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        web.loadUrl(ORIGEN + "index.html")
    }

    private fun archivo(url: Uri): WebResourceResponse {
        val nombre = url.toString().substringBefore('?').removePrefix(ORIGEN)
        val tipo = TIPOS[nombre.substringAfterLast('.')]
        val datos = if (tipo != null && Regex("[a-z0-9-]+\\.[a-z0-9]+").matches(nombre)) runCatching { assets.open("interfaz/$nombre") }.getOrNull() else null
        return if (datos == null) WebResourceResponse("text/plain", "utf-8", 404, "No", null, null) else WebResourceResponse(tipo, "utf-8", datos)
    }

    /** Un WebView muy viejo se actualiza en Play Store: se dice, en vez de dejar la pantalla en blanco. */
    private fun webViewAlDia(): Boolean {
        val p = WebView.getCurrentWebViewPackage()
        val version = p?.versionName?.substringBefore('.')?.toIntOrNull() ?: return true
        if (version >= WEBVIEW_MINIMO) return true
        raiz.addView(TextView(this).apply {
            text = "Toque aquí para actualizar «Android System WebView» en Play Store.\n\nAurora lo necesita para dibujar su pantalla. Su agenda está a salvo."
            setTextColor(Color.WHITE); textSize = 18f; gravity = Gravity.CENTER; setPadding(80, 0, 80, 0)
            setOnClickListener { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${p.packageName}"))) } }
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        return false
    }

    /** Con el teclado abierto la interfaz se encoge y ya no toca la barra de gestos. */
    @Suppress("DEPRECATION")
    private fun acomoda(v: View, i: WindowInsets) {
        val d = resources.displayMetrics.density
        val arriba: Int; val abajo: Int; val teclado: Int
        if (Build.VERSION.SDK_INT >= 30) {
            val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            arriba = b.top; abajo = b.bottom; teclado = i.getInsets(WindowInsets.Type.ime()).bottom
        } else {
            arriba = i.systemWindowInsetTop
            val b = i.systemWindowInsetBottom
            if (b > 140 * d) { teclado = b; abajo = 0 } else { teclado = 0; abajo = b }
        }
        v.setPadding(0, 0, 0, teclado)
        margenes = "${(arriba / d).toInt()},${if (teclado > 0) 0 else (abajo / d).toInt()}"
        js("window.bordes && bordes($margenes)")
    }

    // ---------------------------------------------------------------- hablarle a la interfaz

    private fun js(codigo: String) { if (::web.isInitialized) web.evaluateJavascript(codigo, null) }

    /** Le cuenta algo a la interfaz (gestos.js, FROM). [dato]: texto, número, sí o no, JSONObject o JSONArray. */
    fun decir(que: String, dato: Any) {
        val d = if (dato is String) JSONObject.quote(dato) else dato.toString()
        runOnUiThread { if (!isDestroyed) js("window.desdeApp && desdeApp('$que', $d)") }
    }

    /** Los íconos de las barras del sistema y el fondo que se ve mientras algo se acomoda. */
    fun barras() {
        Palette.follow(this)
        window.paintBars()
        raiz.setBackgroundColor(if (Palette.dark) NOCHE else DIA)
    }

    fun letra() { if (::web.isInitialized) web.settings.textZoom = TextScale.percent(this) }

    fun despierta(si: Boolean) {
        if (si) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Pide todo lo que pudo haber cambiado. */
    fun alDia() {
        CalendarReader.forget()   // pudo haber citas nuevas
        AgendaStore.refresh()
        hoy.pide()
        hoy.pideSabido()
    }

    // ---------------------------------------------------------------- modo coche

    fun estadoCoche(): JSONObject {
        val falta = CarPrefs.missing(this)
        return JSONObject().put("on", CarVoiceService.running || CarVoiceService.starting).put("st", CarBus.state.name).put("live", CarBus.live)
            .put("need", falta != null && !VoskModel.downloading).put("pct", if (VoskModel.downloading) VoskModel.progress else -1)
            .put("err", if (CarVoiceService.running) "" else CarPrefs.lastError(this)).put("brief", CarPrefs.briefing(this))
    }

    fun coche() = decir("coche", estadoCoche())

    /** Enciende el servicio y pone encima la pantalla del coche, que también se ve con el teléfono bloqueado. */
    fun enciendeCoche() {
        if (CarVoiceService.running) { abreCoche(); return }
        val falta = CarPrefs.missing(this)
        if (falta != null) { CarPrefs.setLastError(this, falta); coche(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), Conexiones.PERMISO_MICROFONO); return
        }
        CarPrefs.setLastError(this, "")
        CarVoiceService.start(this)
        coche()
        espera.postDelayed({ if (!isDestroyed && visible) abreCoche() }, 620)   // la esfera termina de crecer y la otra pantalla sigue desde ahí
    }

    @Suppress("DEPRECATION")
    private fun abreCoche() { startActivity(Intent(this, CarActivity::class.java)); overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out) }

    // ---------------------------------------------------------------- entrar, salir y volver

    /** Los atajos del ícono («Háblale», «Escríbele», «Compras») y el botón de encendido. Cualquier otra cosa se ignora. */
    private fun destino(i: Intent?) {
        ir = when {
            i == null -> ""
            i.action == Intent.ACTION_ASSIST || i.getBooleanExtra(EXTRA_ASSIST, false) -> {
                charla.pantalla = i.getStringExtra(EXTRA_SCREEN)?.trim()?.takeIf { it.isNotEmpty() }
                "hablar"
            }
            i.getBooleanExtra(QuickStart.EXTRA_TYPE, false) -> "escribir"
            i.getStringExtra(QuickStart.EXTRA_OPEN) == "compras" -> "compras"
            else -> ""
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        destino(intent)
        if (ir.isNotEmpty()) decir("ir", ir)
    }

    /** Atrás cierra primero lo que esté abierto; si no hay nada, Aurora queda atrás sin cerrarse. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!::web.isInitialized) { finish(); return }
        web.evaluateJavascript("window.atras ? atras() : false") { if (it != "true") moveTaskToBack(true) }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            Conexiones.ARCHIVO_PALABRA -> if (resultCode == RESULT_OK) data?.data?.let { conexiones.archivoDePalabra(it) }
            Charla.VOZ_DE_GOOGLE -> charla.deGoogle(if (resultCode == RESULT_OK) data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() else null)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val dado = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        conexiones.respondieron(requestCode, dado)
        CalendarReader.forget(); js("window.volver && volver()")
        if (requestCode == Charla.PERMISO_HABLAR && dado) charla.escuchaSola()
    }

    /** El teléfono cambió de claro a oscuro, de letra o de tamaño: la interfaz se queda donde estaba. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        letra(); barras()
        decir("tema", if (Look.dark(this)) "noche" else "dia")
    }

    private val delCoche: (CarState) -> Unit = { coche() }

    override fun onResume() {
        super.onResume()
        visible = true
        citasNuevas = { decir("citas", true) }
        if (!::web.isInitialized) return
        web.onResume()
        CarBus.listener = delCoche
        js("window.volver && volver()")
        coche()
        conexiones.revisa()
        alDia()
    }

    override fun onPause() {
        visible = false
        citasNuevas = null
        salio = android.os.SystemClock.elapsedRealtime()
        if (::web.isInitialized) {
            AgendaStore.sendDelayed()   // lo que esperaba su «Deshacer» se manda ya
            hoy.pausa()
            charla.pausa()
            if (CarBus.listener === delCoche) CarBus.listener = null
            web.onPause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        espera.removeCallbacksAndMessages(null)
        AgendaStore.unlisten(agendaCambio)
        AgendaStore.onError = null
        AgendaStore.onQuestion = null
        AuroraVoice.onSpeaking = null
        charla.fin()
        if (::web.isInitialized) { raiz.removeView(web); web.destroy() }
        super.onDestroy()
    }
}
