package com.aurora

import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/*
 * Aurora como «asistente digital» del teléfono: así se abre al mantener presionado el botón de encendido (si la marca
 * lo permite) y, si activas «usar texto de la pantalla», recibe lo que hay en pantalla SOLO en el momento en que la llamas.
 * Se elige en Ajustes > Apps > Apps predeterminadas > Asistente digital.
 */

/** El servicio que Android exige para aparecer en la lista de asistentes. No escucha nada por su cuenta. */
class AuroraAssistService : VoiceInteractionService() {
    /** 0.33: el gesto del asistente con el teléfono bloqueado. */
    override fun onLaunchVoiceAssistFromKeyguard() { startActivity(CarActivity.conBoton(this)) }
}

class AuroraAssistSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = AuroraAssistSession(this)
}

/** La sesión no dibuja nada propio: abre la app de Aurora escuchando, con el texto de la pantalla si Android lo dio. */
class AuroraAssistSession(ctx: Context) : VoiceInteractionSession(ctx) {
    private var opened = false

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        opened = false
        // si Android no manda la pantalla (no activaste «usar texto de la pantalla»), se abre igual tras un instante
        val locked = context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
        val wantsAssist = showFlags and SHOW_WITH_ASSIST != 0 && !locked
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ open(null) }, if (wantsAssist) 900L else 0L)
    }

    @Deprecated("Deprecated in Java")
    override fun onHandleAssist(data: Bundle?, structure: AssistStructure?, content: AssistContent?) {
        open(structure?.let { AssistText.from(it) })
    }

    private fun open(screen: String?) {
        if (opened) return
        opened = true
        // 0.33: bloqueado, la app no se puede ver; se abre la pantalla de voz, que va encima del bloqueo y escucha enseguida
        if (context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) {
            runCatching { context.startActivity(CarActivity.conBoton(context)) }
            hide()
            return
        }
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_ASSIST, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (!screen.isNullOrBlank()) intent.putExtra(MainActivity.EXTRA_SCREEN, screen)
        runCatching { if (Build.VERSION.SDK_INT >= 28) startAssistantActivity(intent) else context.startActivity(intent) }
            .onFailure { runCatching { context.startActivity(intent) } }
        hide()
    }
}

/** Saca el texto visible de la pantalla, con tope (no se manda más de lo necesario). */
object AssistText {
    const val MAX = 3500

    fun from(s: AssistStructure): String {
        val out = StringBuilder()
        for (i in 0 until s.windowNodeCount) {
            walk(s.getWindowNodeAt(i).rootViewNode, out)
            if (out.length >= MAX) break
        }
        return out.toString().trim().take(MAX)
    }

    private fun walk(n: AssistStructure.ViewNode?, out: StringBuilder) {
        if (n == null || out.length >= MAX) return
        // sin campos de contraseña
        val password = n.inputType and android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        val t = n.text?.toString()?.trim().orEmpty()
        if (t.isNotEmpty() && !password) out.append(t).append('\n')
        for (i in 0 until n.childCount) walk(n.getChildAt(i), out)
    }
}

/**
 * Al elegir a Aurora como asistente, Android también la toma como «reconocedor de voz» del teléfono. Ella no tiene uno
 * propio: este servicio pasa todo al reconocedor que ya tenías (normalmente el de Google), para que el dictado siga igual.
 */
class AuroraRecognitionService : RecognitionService() {
    private var inner: SpeechRecognizer? = null

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        val cb = listener ?: return
        inner?.destroy()
        val other = Recognizers.other(this)
        if (other == null) { runCatching { cb.error(SpeechRecognizer.ERROR_CLIENT) }; return }
        val r = SpeechRecognizer.createSpeechRecognizer(this, other)
        inner = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { runCatching { cb.readyForSpeech(params ?: Bundle()) } }
            override fun onBeginningOfSpeech() { runCatching { cb.beginningOfSpeech() } }
            override fun onRmsChanged(rmsdB: Float) { runCatching { cb.rmsChanged(rmsdB) } }
            override fun onBufferReceived(buffer: ByteArray?) { if (buffer != null) runCatching { cb.bufferReceived(buffer) } }
            override fun onEndOfSpeech() { runCatching { cb.endOfSpeech() } }
            override fun onError(error: Int) { runCatching { cb.error(error) } }
            override fun onResults(results: Bundle?) { runCatching { cb.results(results ?: Bundle()) } }
            override fun onPartialResults(partialResults: Bundle?) { runCatching { cb.partialResults(partialResults ?: Bundle()) } }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(recognizerIntent ?: Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH))
    }

    override fun onStopListening(listener: Callback?) { inner?.stopListening() }

    override fun onCancel(listener: Callback?) { inner?.cancel() }

    override fun onDestroy() {
        inner?.destroy()
        inner = null
        super.onDestroy()
    }
}

/** El reconocedor de voz de otra app (preferido el de Google), nunca el de Aurora misma. */
object Recognizers {
    fun other(ctx: Context): ComponentName? {
        val found = runCatching {
            ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        }.getOrNull().orEmpty()
            .mapNotNull { it.serviceInfo }
            .filter { it.packageName != ctx.packageName }
        val pick = found.firstOrNull { it.packageName == "com.google.android.googlequicksearchbox" }
            ?: found.firstOrNull { it.packageName.startsWith("com.google") } ?: found.firstOrNull()
        return pick?.let { ComponentName(it.packageName, it.name) }
    }

    /** Verdadero si el reconocedor del sistema es el de Aurora (la eligieron como asistente). */
    fun systemIsAurora(ctx: Context): Boolean = runCatching {
        android.provider.Settings.Secure.getString(ctx.contentResolver, "voice_recognition_service")
            ?.startsWith(ctx.packageName + "/") == true
    }.getOrDefault(false)
}
