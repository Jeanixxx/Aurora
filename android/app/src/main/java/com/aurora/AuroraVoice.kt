package com.aurora

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/**
 * La única voz de Aurora. La pantalla, el modo coche y los recordatorios hablan por aquí, así que
 * comparten la misma voz, la misma limpieza del texto y una sola cola (un recordatorio espera a que
 * termine la respuesta en curso). Usa el motor de voz del teléfono, o el que elijas en «Voz de Aurora» (0.25).
 */
object AuroraVoice {
    private class Item(val parts: List<String>, val done: () -> Unit)

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var appCtx: Context? = null
    private val queue = ArrayDeque<Item>()
    private var current: Item? = null
    private var seq = 0
    private var focus: FocusAdapter? = null

    @Volatile var speaking = false
        private set

    @Volatile private var sono = 0L
    /** 0.35: ¿dijo algo después de [t] (elapsedRealtime)? Lo oído entonces pudo ser su propia voz. */
    fun sonoDesde(t: Long) = speaking || sono > t
    /** Está diciendo algo o tiene algo por decir. */
    val ocupada get() = current != null || queue.isNotEmpty()

    /** Avisa a la pantalla cuando empieza o termina de hablar (se llama en el hilo principal). */
    var onSpeaking: ((Boolean) -> Unit)? = null

    private fun onMain(block: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) }

    /** El motor de voz del teléfono no arrancó tras varios intentos (la voz queda muda hasta reintentar). */
    @Volatile var failed = false
        private set
    private var attempts = 0

    fun init(ctx: Context) {
        if (tts != null) return
        appCtx = ctx.applicationContext
        focus = FocusAdapter(appCtx!!)
        create()
    }

    /** Reintenta desde cero (p. ej. tras actualizar la app el motor puede tardar en estar disponible). */
    fun retry() = onMain {
        if (tts != null && ready) return@onMain
        tts?.shutdown(); tts = null; ready = false; failed = false; attempts = 0
        create()
    }

    private fun create() {
        val ctx = appCtx ?: return
        val listener = TextToSpeech.OnInitListener { status ->
            onMain {
                if (status == TextToSpeech.SUCCESS) {
                    ready = true; failed = false; attempts = 0
                    applyVoice(); pump()
                } else {
                    ready = false
                    tts?.shutdown(); tts = null
                    if (++attempts <= 3) main.postDelayed({ if (tts == null) create() }, 1500L * attempts)
                    else { failed = true; drainSilently() }
                }
            }
        }
        // 0.25: el motor elegido en «Voz de Aurora» (p. ej. el neuronal sin conexión); sin elección, el del teléfono
        val engine = EnginePick.chosen(prefs()?.getString(ENGINE, null), engines().map { it.first })
        val t = if (engine != null) TextToSpeech(ctx, listener, engine) else TextToSpeech(ctx, listener)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { onMain { setSpeaking(true) } }
            // solo cuenta el fin de lo que se está diciendo AHORA: un aviso tardío de algo ya callado no adelanta la cola
            override fun onDone(utteranceId: String?) { onMain { if (utteranceId != null && utteranceId == "a$seq-last") finishCurrent() } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { onMain { if (utteranceId?.startsWith("a$seq-") == true) { tts?.stop(); finishCurrent() } } }
        })
        tts = t
    }

    /** Sin motor de voz nadie leerá lo pendiente: se avisa que "terminó" para que el modo coche no se quede colgado. */
    private fun drainSilently() {
        val pending = queue.toList(); queue.clear()
        pending.forEach { it.done() }
    }

    private fun setSpeaking(v: Boolean) {
        if (speaking == v) return
        speaking = v
        sono = android.os.SystemClock.elapsedRealtime()
        onSpeaking?.invoke(v)
    }

    val isReady get() = ready

    /** ¿El motor sabe hablar español? Vale aunque no liste voces sueltas (algunos teléfonos las marcan "no instaladas"). */
    fun spanishWorks(): Boolean {
        val t = tts ?: return false
        return listOf(Locale("es", "MX"), Locale("es", "US"), Locale("es", "ES"), Locale("es")).any {
            runCatching { t.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }.getOrDefault(false)
        }
    }

    /** Voces en español realmente instaladas, de mejor a peor. */
    fun voices(): List<VoiceInfo> = VoicePick.ranked(installed().map(::info))

    private fun installed(): List<Voice> =
        (tts?.voices ?: emptySet()).filter { !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }

    private fun info(v: Voice) = VoiceInfo(v.name, v.locale.toLanguageTag(), v.quality, v.isNetworkConnectionRequired)

    private fun prefs() = appCtx?.getSharedPreferences("aurora", Context.MODE_PRIVATE)

    /** Nombre de la voz en uso: la elegida por el usuario si sigue instalada; si no, la mejor. */
    fun chosenName(): String? {
        val ranked = voices()
        val saved = prefs()?.getString("voice", null)
        return ranked.firstOrNull { it.name == saved }?.name ?: ranked.firstOrNull()?.name
    }

    private fun applyVoice() {
        val t = tts ?: return
        val name = chosenName()
        val voice = installed().firstOrNull { it.name == name }
        if (voice != null) t.voice = voice else t.language = Locale("es", "MX")
    }

    fun choose(name: String) {
        prefs()?.edit()?.putString("voice", name)?.apply()
        onMain { applyVoice() }
    }

    /** Pasa a la siguiente voz de la lista (vuelve a la primera al llegar al final) y devuelve su nombre. */
    fun next(): String? {
        val ranked = voices()
        if (ranked.isEmpty()) return null
        val i = ranked.indexOfFirst { it.name == chosenName() }
        val n = ranked[(i + 1) % ranked.size].name
        choose(n)
        return n
    }

    /** Motores de voz instalados (paquete, nombre visible), en el orden que da Android. */
    fun engines(): List<Pair<String, String>> {
        val ctx = appCtx ?: return emptyList()
        val pm = ctx.packageManager
        return pm.queryIntentServices(android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
            .map { it.serviceInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
    }

    /** Nombre visible del motor en uso; null = el predeterminado del teléfono. */
    fun engineLabel(): String? {
        val list = engines()
        val pkg = EnginePick.chosen(prefs()?.getString(ENGINE, null), list.map { it.first }) ?: return null
        return list.firstOrNull { it.first == pkg }?.second
    }

    /** Pasa al siguiente motor instalado (después del último, el del teléfono) y lo arranca de cero. */
    fun nextEngine() = onMain {
        val list = engines().map { it.first }
        val pkg = EnginePick.next(EnginePick.chosen(prefs()?.getString(ENGINE, null), list), list)
        // las voces son de cada motor: la elegida en el anterior ya no aplica
        prefs()?.edit()?.putString(ENGINE, pkg)?.remove("voice")?.apply()
        tts?.shutdown(); tts = null; ready = false; failed = false; attempts = 0
        create()
    }

    private const val ENGINE = "voice_engine"

    fun sample() = say("Hola, soy Aurora. Así sueno.")

    fun say(text: String, done: () -> Unit = {}) = onMain {
        val limit = (TextToSpeech.getMaxSpeechInputLength() - 200).coerceAtLeast(500)
        val parts = SpeechText.chunks(SpeechText.clean(text), limit)
        if (parts.isEmpty()) { done(); return@onMain }
        queue.addLast(Item(parts, done))
        if (tts == null && failed) retry() // el motor no arrancó antes: un nuevo intento al pedirle hablar
        pump()
    }

    private fun pump() {
        val t = tts ?: return
        if (!ready || current != null) return
        val item = queue.removeFirstOrNull() ?: return
        current = item
        focus?.acquire() // Spotify baja el volumen mientras Aurora habla
        seq++
        watch(seq, item)
        for ((i, part) in item.parts.withIndex()) {
            val id = if (i == item.parts.lastIndex) "a$seq-last" else "a$seq-$i"
            if (t.speak(part, TextToSpeech.QUEUE_ADD, null, id) != TextToSpeech.SUCCESS) { // no se pudo ni encolar: no esperar un fin que no llegará
                t.stop(); finishCurrent(); return
            }
        }
    }

    /**
     * Si el servicio de voz muere a media frase (se actualiza o Android lo cierra), nunca avisa que terminó y todo
     * quedaría mudo y el modo coche colgado en «hablando». Con margen de sobra para la longitud del texto, se corta,
     * se da por terminado y se rehace el motor.
     */
    private fun watch(id: Int, item: Item) {
        val chars = item.parts.sumOf { it.length }
        main.postDelayed({
            if (current === item && seq == id) {
                tts?.stop(); tts?.shutdown(); tts = null; ready = false
                finishCurrent()
                create()
            }
        }, 6000L + 120L * chars)
    }

    private fun finishCurrent() {
        val item = current ?: return
        current = null
        setSpeaking(false)
        if (queue.isEmpty()) focus?.release()
        item.done()
        pump()
    }

    /** Calla de inmediato y descarta lo pendiente (sin llamar a los "terminé" de lo descartado). */
    fun stop() = onMain {
        queue.clear()
        current = null
        tts?.stop()
        focus?.release()
        setSpeaking(false)
    }
}
