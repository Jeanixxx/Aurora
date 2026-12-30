package com.aurora

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import org.json.JSONObject

/**
 * 0.32: hablar con Aurora desde la pantalla: oír, preguntarle al hub y decir la respuesta. No dibuja nada: le va contando a la interfaz lo
 * que pasa (MainActivity.decir) y ella lo pinta. Antes vivía repartido entre MainActivity, ChatLog y Composer.
 * Todo corre en el hilo principal; la red va en los hilos de [ChatTurn].
 */
class Charla(private val act: MainActivity) {
    companion object { const val PERMISO_HABLAR = 21; const val VOZ_DE_GOOGLE = 7 }

    private val earsLazy = lazy { AuroraEars(act) }
    private val ears by earsLazy
    private var oyendo = false
    private var nivelEn = 0L
    private var ultimo: Pair<String, Boolean>? = null
    // 0.35: seguir escuchando después de contestar
    private var siguiendo = false                  // se quedó escuchando por su cuenta: si no oye nada, se cierra callada
    private var sueltas = 0                        // cuántas veces seguidas
    private var preguntaba = false                 // terminó preguntando: «ya» o «listo» son la respuesta
    private var repinta: (() -> Unit)? = null      // vuelve a poner en pantalla la última respuesta, sin decirla
    /** Lo que se veía en pantalla al llamarla con el botón de encendido; viaja con el siguiente mensaje y se olvida. */
    var pantalla: String? = null

    // ---------------------------------------------------------------- oír

    /** Abre el micrófono. "" si ya escucha; "permiso" si lo está pidiendo; si no, por qué no se puede. */
    fun escucha(): String { sueltas = 0; return abre(0) }

    private fun abre(ms: Long): String {
        if (act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), PERMISO_HABLAR)
            return "permiso"
        }
        if (CarVoiceService.activo) return if (CarVoiceService.running) "El modo coche está usando el micrófono" else "Ya te estoy escuchando"
        if (ms == 0L) AuroraVoice.stop()   // no escucharse a sí misma
        oyendo = true
        siguiendo = ms > 0
        val desde = SystemClock.elapsedRealtime()
        ears.listen(object : AuroraEars.Callbacks {
            override fun onLevel(v: Float) {
                val t = SystemClock.uptimeMillis()
                if (t - nivelEn >= 45) { nivelEn = t; act.decir("nivel", v.toDouble()) }
            }
            override fun onPartial(t: String) = act.decir("parcial", t)
            override fun onText(t: String?) {
                act.runOnUiThread { oyendo = false }
                if (ms > 0) {
                    if (t.isNullOrBlank() || AuroraVoice.sonoDesde(desde) || (!preguntaba && Seguir.despedida(t))) cierraCallada() else { siguiendo = false; act.decir("dijo", t) }
                } else if (t.isNullOrBlank()) act.decir("nada", AuroraEars.describe(SpeechRecognizer.ERROR_NO_MATCH)) else act.decir("dijo", t)
            }
            override fun onError(code: Int, message: String) {
                act.runOnUiThread {
                    oyendo = false
                    if (ms > 0) cierraCallada()
                    else if (!AuroraEars.worthDialog(code) || !vozDeGoogle()) act.decir("nada", message)
                }
            }
        }, ms)
        return ""
    }

    /** 0.35: ya contestó y nadie preguntó nada: se queda escuchando un poco, con la respuesta a la vista, por si quieres decir algo más. */
    private fun sigue(respuesta: String) {
        val audifonos = Audifonos.hay(act.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type })
        val ms = if (sueltas >= Seguir.TOPE || AuroraVoice.ocupada) 0L
                 else Seguir.ms(CarPrefs.seguir(act), false, audifonos, MusicaTelefono.reciente() || (!audifonos && MusicaTelefono.suena(act)))
        if (ms == 0L) return
        sueltas++
        if (abre(ms).isEmpty()) act.decir("escucha", respuesta)
    }

    private fun cierraCallada() { siguiendo = false; repinta?.invoke() }

    /** Aurora empieza a hablar (un recordatorio) mientras seguía escuchando: suelta el micrófono para no oírse. */
    fun hablaElla() { if (siguiendo && oyendo) { oyendo = false; ears.cancel(); cierraCallada() } }

    /** Aurora empieza a escuchar por su cuenta (preguntó algo en voz alta, o acaban de dar el permiso). */
    fun escuchaSola(pregunta: String = "") { if (abre(0).isEmpty()) act.decir("escucha", pregunta) }

    /** «Ya terminé»: entrega lo que entendió hasta ahora. */
    fun termina() { if (oyendo) ears.stop() }

    /** Cerrar la hoja: deja de oír y de hablar. Lo que ya se mandó al hub sigue su camino. */
    fun calla() { siguiendo = false; if (oyendo) { oyendo = false; ears.cancel() }; AuroraVoice.stop() }

    /** Último recurso: la pantalla de voz de Google (la misma de «Hey Google»). */
    private fun vozDeGoogle(): Boolean = runCatching {
        @Suppress("DEPRECATION")
        act.startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX"), VOZ_DE_GOOGLE)
        true
    }.getOrDefault(false)

    fun deGoogle(texto: String?) = if (texto.isNullOrBlank()) act.decir("nada", AuroraEars.describe(SpeechRecognizer.ERROR_NO_MATCH)) else act.decir("dijo", texto)

    // ---------------------------------------------------------------- un turno con el hub

    /** [voz]: vino de tu voz, así que la respuesta se pide corta y se lee en voz alta. [n]: el turno de la interfaz. */
    fun manda(n: Int, texto: String, voz: Boolean) {
        val dicho = texto.trim()
        if (dicho.isEmpty()) return
        ultimo = dicho to voz
        if (siguiendo && oyendo) { oyendo = false; ears.cancel() }   // prefirió escribir
        siguiendo = false
        repinta = null
        Conversation.add(Conversation.Msg(true, dicho))
        val body = JSONObject().put("text", dicho).put("voice", voz)
        pantalla?.let { body.put("screen", it.take(3900)) }
        pantalla = null
        val ctx = act.applicationContext
        fun local(l: SinPc.Respuesta) = SinPcTelefono.json(l).let { j -> act.runOnUiThread { cierra(n, Resp(l.ok, j.toString(), 200), j, voz) } }
        Thread {
            // 0.35: sin la PC, pausar, llamar y otras cosas las hace el teléfono ([SinPc])
            val l = SinPcTelefono.antes(ctx, dicho)
            if (l != null) local(l)
            else ChatTurn.ask(body.toString(), onSentence = { act.decir("frase", JSONObject().put("n", n).put("s", it)) }) { r, json ->
                val d = SinPcTelefono.despues(ctx, dicho, r)
                if (d != null) local(d) else act.runOnUiThread { cierra(n, r, json, voz) }
            }
        }.start()
    }

    fun otraVez(n: Int) { ultimo?.let { (t, v) -> manda(n, t, v) } }

    private fun cierra(n: Int, r: Resp, json: JSONObject?, voz: Boolean) {
        val respuesta = json?.optString("reply")?.takeIf { it.isNotEmpty() } ?: if (r.ok) r.body else HubClient.explain(r)
        val espera = json?.optBoolean("awaiting", false) == true
        val siONo = json?.optBoolean("confirm", false) == true
        val ui = UiCommand.parse(json)
        val ventana = json?.optString("show").orEmpty()
        Conversation.add(Conversation.Msg(false, respuesta, r.ok))
        val cierre = JSONObject().put("n", n).put("ok", r.ok).put("reply", respuesta).put("confirm", siONo).put("awaiting", espera)
            .put("show", ventana).put("stay", json?.optBoolean("stay", false) == true).put("voice", voz)
            .put("again", r.code != HubClient.CUT)   // si el hub sí lo recibió, repetirlo podría hacerlo dos veces
            .put("view", JSONObject().apply { ui?.view?.let { v -> v.calendar?.let { put("calendar", it) }; v.date?.let { put("date", it) }; v.tasks?.let { put("tasks", it) }; v.filter?.let { put("filter", it) } } })
        act.decir("cierra", cierre)
        var recibo: JSONObject? = null
        preguntaba = Seguir.pregunta(respuesta, espera)
        repinta = { act.decir("cierra", JSONObject(cierre.toString()).put("voice", false)); recibo?.let { act.decir("recibo", it) } }
        // lo que se anotó en este turno, con sus datos ya al día
        val ops = ui?.ops.orEmpty()
        if (ops.isNotEmpty()) AgendaStore.refresh { recibo = JSONObject().put("n", n).put("l", Interfaz.recibo(ops, AgendaStore.state, AgendaStore.today())).also { act.decir("recibo", it) } }
        else if (ventana.isNotEmpty()) AgendaStore.refresh()
        if (r.ok) act.hoy.pide()
        // si Aurora pregunta «¿lo envío?», escucha la contestación sin que toques el micrófono
        val seVa = ventana.isNotEmpty() && json?.optBoolean("stay", false) == true   // abrió la ventana que le pediste: no se le pone encima
        if (voz) AuroraVoice.say(respuesta) {
            if (oyendo || !MainActivity.visible || act.isDestroyed) return@say
            if (espera) escuchaSola(respuesta) else if (r.ok && !seVa) sigue(respuesta)
        }
    }

    /** Al volver la conexión, algo de lo que cambiaste sin red chocó con la PC: Aurora lo pregunta. En el coche, además, lo dice. */
    fun pregunta(q: String) {
        Conversation.add(Conversation.Msg(false, q))
        act.decir("pregunta", q)
        if (CarVoiceService.running) AuroraVoice.say(q)
    }

    /** La pantalla se va: el micrófono se suelta. */
    fun pausa() { if (oyendo && siguiendo) { oyendo = false; ears.cancel(); cierraCallada() } else if (oyendo) { oyendo = false; ears.cancel(); act.decir("nada", "Dejé de escuchar al salir.") } }
    fun fin() { if (earsLazy.isInitialized()) ears.cancel() }   // no crear un reconocedor solo para cancelarlo
}
