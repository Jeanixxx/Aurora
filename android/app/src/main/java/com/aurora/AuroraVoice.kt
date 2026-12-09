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
 * termine la respuesta en curso). Usa el motor de voz de Google del teléfono, gratis.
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

    /** Avisa a la pantalla cuando empieza o termina de hablar (se llama en el hilo principal). */
    var onSpeaking: ((Boolean) -> Unit)? = null

    private fun onMain(block: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) }

    fun init(ctx: Context) {
        if (tts != null) return
        appCtx = ctx.applicationContext
        focus = FocusAdapter(appCtx!!)
        val t = TextToSpeech(appCtx) { status ->
            onMain {
                ready = status == TextToSpeech.SUCCESS
                if (ready) { applyVoice(); pump() }
            }
        }
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { onMain { setSpeaking(true) } }
            override fun onDone(utteranceId: String?) { if (utteranceId?.endsWith("-last") == true) onMain { finishCurrent() } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { onMain { finishCurrent() } }
        })
        tts = t
    }

    private fun setSpeaking(v: Boolean) {
        if (speaking == v) return
        speaking = v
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

    fun sample() = say("Hola, soy Aurora. Así sueno.")

    fun say(text: String, done: () -> Unit = {}) = onMain {
        val limit = (TextToSpeech.getMaxSpeechInputLength() - 200).coerceAtLeast(500)
        val parts = SpeechText.chunks(SpeechText.clean(text), limit)
        if (parts.isEmpty()) { done(); return@onMain }
        queue.addLast(Item(parts, done))
        pump()
    }

    private fun pump() {
        val t = tts ?: return
        if (!ready || current != null) return
        val item = queue.removeFirstOrNull() ?: return
        current = item
        focus?.acquire() // Spotify baja el volumen mientras Aurora habla
        seq++
        item.parts.forEachIndexed { i, part ->
            val id = if (i == item.parts.lastIndex) "a$seq-last" else "a$seq-$i"
            t.speak(part, TextToSpeech.QUEUE_ADD, null, id)
        }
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
