package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class Fakes {
    val log = mutableListOf<String>()
    val states = mutableListOf<CarState>()
    var wakeCb: (() -> Unit)? = null
    var onText: ((String?) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var hubDone: ((String, Boolean) -> Unit)? = null
    var sayDone: (() -> Unit)? = null
    var hubAsked: String? = null
    val said = mutableListOf<String>()
    var listens = 0

    val wake = object : WakeEngine {
        override fun start(onWake: () -> Unit) { log += "wake.start"; wakeCb = onWake }
        override fun stop() { log += "wake.stop" }
    }
    val input = object : SpeechInput {
        override fun listen(onText: (String?) -> Unit, onError: (String) -> Unit) { listens++; this@Fakes.onText = onText; this@Fakes.onError = onError }
        override fun cancel() { log += "input.cancel" }
    }
    val hub = object : HubPort {
        override fun ask(text: String, done: (String, Boolean) -> Unit) { hubAsked = text; hubDone = done }
    }
    val speaker = object : Speaker {
        override fun say(text: String, done: () -> Unit) { said += text; sayDone = done }
        override fun stop() { log += "speaker.stop" }
    }
    val focus = object : AudioFocusPort {
        override fun acquire() { log += "focus.acquire" }
        override fun release() { log += "focus.release" }
    }
    val cue = object : Cue { override fun beep() { log += "beep" }; override fun fin() { log += "fin" } }

    fun session() = CarSession(wake, input, hub, speaker, focus, cue) { states += it }
}

class CarSessionTest {
    @Test fun alDejarDeEscucharSuenaElFin() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!()
        assertEquals(0, f.log.count { it == "fin" })
        f.onText!!("qué hora es")
        assertEquals(1, f.log.count { it == "fin" })
        assertTrue(f.log.indexOf("fin") > f.log.indexOf("beep"))
    }

    /** 0.35.2: apagarla no es «ya te oí»; un silencio tras el tono de inicio sí avisa que dejó de escuchar. */
    @Test fun elFinNoSuenaAlApagarla() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!(); s.stop()
        assertEquals(0, f.log.count { it == "fin" })
        val g = Fakes(); g.session().apply { start() }; g.wakeCb!!(); g.onText!!(null)
        assertEquals(1, g.log.count { it == "fin" })
    }

    @Test fun happyPath() {
        val f = Fakes(); val s = f.session()
        s.start()
        assertEquals(CarState.WAITING, s.state)
        f.wakeCb!!()
        assertTrue(f.log.containsAll(listOf("wake.stop", "beep", "focus.acquire")))
        f.onText!!("qué hora es")
        assertEquals("qué hora es", f.hubAsked)
        f.hubDone!!("Son las tres.", false)
        assertEquals(listOf("Son las tres."), f.said)
        f.sayDone!!()
        assertEquals(listOf(CarState.WAITING, CarState.LISTENING, CarState.THINKING, CarState.SPEAKING, CarState.WAITING), f.states)
        assertEquals(2, f.log.count { it == "wake.start" })
        assertTrue(f.log.contains("focus.release"))
    }

    @Test fun wakeWhileBusyIsIgnored() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!(); f.wakeCb!!()
        assertEquals(1, f.listens)
    }

    @Test fun silenceReturnsToWaitingWithoutHub() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!(); f.onText!!(null)
        assertEquals(null, f.hubAsked)
        assertTrue(f.said.isEmpty())
        assertEquals(CarState.WAITING, s.state)
        assertTrue(f.log.contains("focus.release"))
    }

    @Test fun speechErrorIsSpokenThenWaits() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!(); f.onError!!("No te escuché")
        assertEquals(listOf("No te escuché"), f.said)
        f.sayDone!!()
        assertEquals(CarState.WAITING, s.state)
    }

    @Test fun hubErrorMessageIsSpoken() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!(); f.onText!!("hola"); f.hubDone!!("No llego al hub.", false)
        assertEquals(listOf("No llego al hub."), f.said)
    }

    @Test fun stopMidTurnCancelsAndReleases() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!(); f.onText!!("hola")
        s.stop()
        assertEquals(CarState.STOPPED, s.state)
        assertTrue(f.log.containsAll(listOf("focus.release", "speaker.stop", "input.cancel", "wake.stop")))
        f.hubDone!!("tarde", false)
        assertTrue(f.said.isEmpty())
    }

    @Test fun lateReplyAfterRestartIsIgnored() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!(); f.onText!!("hola")
        val oldDone = f.hubDone!!
        s.stop(); s.start()
        oldDone("respuesta vieja", false)
        assertFalse(f.said.contains("respuesta vieja"))
        assertEquals(CarState.WAITING, s.state)
    }

    @Test fun followUpListensWithoutWakeWord() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!(); f.onText!!("dile a mamá que llego tarde")
        f.hubDone!!("¿La envío?", true); f.sayDone!!()
        assertEquals(CarState.LISTENING, s.state)
        assertEquals(2, f.listens)
        assertEquals(1, f.log.count { it == "wake.start" }) // la palabra no se reanudó todavía
        assertEquals(2, f.log.count { it == "beep" })       // suena de nuevo al abrir el micrófono para tu respuesta
        f.onText!!("sí"); f.hubDone!!("Enviado.", false); f.sayDone!!()
        assertEquals(CarState.WAITING, s.state)
        assertEquals(2, f.log.count { it == "wake.start" })
    }

    @Test fun followUpSilenceAsksOnceMoreThenGivesUpPolitely() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!(); f.onText!!("x"); f.hubDone!!("¿La envío?", true); f.sayDone!!()
        f.onText!!(null)                                   // primer silencio: no se rinde, pregunta si sigues ahí
        assertEquals(CarState.SPEAKING, s.state)
        assertEquals("¿Sigues ahí? Te escucho.", f.said.last())
        f.sayDone!!()
        assertEquals(CarState.LISTENING, s.state)
        f.onText!!(null)                                   // segundo silencio: se despide sin enviar nada
        assertEquals(CarState.SPEAKING, s.state)
        assertTrue(f.said.last().startsWith("Está bien"))
        f.sayDone!!()
        assertEquals(CarState.WAITING, s.state)
        assertTrue(f.log.contains("focus.release"))
    }

    @Test fun answeringAfterTheReminderStillWorks() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!(); f.onText!!("x"); f.hubDone!!("¿La envío?", true); f.sayDone!!()
        f.onText!!(null); f.sayDone!!()
        f.onText!!("sí")
        assertEquals("sí", f.hubAsked)
        f.hubDone!!("Enviado.", false); f.sayDone!!()
        assertEquals(CarState.WAITING, s.state)
    }

    @Test fun tapToHushStopsSpeechAndWaitsForTheWakeWord() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!(); f.onText!!("cuéntame algo"); f.hubDone!!("Había una vez...", false)
        s.hush()
        assertTrue(f.log.contains("speaker.stop"))
        assertEquals(CarState.WAITING, s.state)
        f.sayDone!!()                                      // un fin de voz tardío no debe romper nada
        assertEquals(CarState.WAITING, s.state)
        assertEquals(2, f.log.count { it == "wake.start" })
    }

    @Test fun hushIsIgnoredWhenNotSpeaking() {
        val f = Fakes(); val s = f.session()
        s.start(); s.hush()
        assertEquals(CarState.WAITING, s.state)
        assertFalse(f.log.contains("speaker.stop"))
    }

    @Test fun greetSpeaksTheBriefingThenReturnsToWaiting() {
        val f = Fakes(); val s = f.session()
        s.start(); s.greet("Buenos días, hoy tienes una cita.")
        assertEquals(CarState.SPEAKING, s.state)
        assertEquals(listOf("Buenos días, hoy tienes una cita."), f.said)
        assertTrue(f.log.contains("focus.acquire"))
        f.sayDone!!()
        assertEquals(CarState.WAITING, s.state)
    }

    @Test fun greetIsSkippedIfTheUserAlreadySpoke() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!()
        s.greet("Buenos días")
        assertTrue(f.said.isEmpty())
        assertEquals(CarState.LISTENING, s.state)
    }

    @Test fun followUpsAreLimited() {
        val f = Fakes(); val s = f.session()
        s.start(); f.wakeCb!!(); f.onText!!("x")
        repeat(CarSession.MAX_FOLLOW_UPS) { f.hubDone!!("¿?", true); f.sayDone!!(); f.onText!!("y") }
        f.hubDone!!("¿?", true); f.sayDone!!()
        assertEquals(CarState.WAITING, s.state)
    }
}

class CarSessionStreamingTest {
    private class Rig {
        val said = mutableListOf<String>()
        val sayDone = mutableListOf<() -> Unit>()
        val states = mutableListOf<CarState>()
        var wakeCb: (() -> Unit)? = null
        var onText: ((String?) -> Unit)? = null
        var sentence: ((String) -> Unit)? = null
        var done: ((String, Boolean) -> Unit)? = null
        var listens = 0
        val session = CarSession(
            object : WakeEngine { override fun start(onWake: () -> Unit) { wakeCb = onWake }; override fun stop() {} },
            object : SpeechInput {
                override fun listen(onText: (String?) -> Unit, onError: (String) -> Unit) { listens++; this@Rig.onText = onText }
                override fun cancel() {}
            },
            object : HubPort {
                override fun ask(text: String, done: (String, Boolean) -> Unit) { this@Rig.done = done }
                override fun askStreaming(text: String, onSentence: (String) -> Unit, done: (String, Boolean) -> Unit) {
                    sentence = onSentence; this@Rig.done = done
                }
            },
            object : Speaker { override fun say(text: String, done: () -> Unit) { said += text; sayDone += done }; override fun stop() {} },
            object : AudioFocusPort { override fun acquire() {}; override fun release() {} },
            object : Cue { override fun beep() {} },
        ) { states += it }

        fun ask() { session.start(); wakeCb!!(); onText!!("cuéntame") }
        fun finishSaying() { sayDone.removeAt(0)() }
    }

    @Test fun speaksTheFirstSentenceBeforeTheReplyIsComplete() {
        val r = Rig(); r.ask()
        assertEquals(CarState.THINKING, r.session.state)
        r.sentence!!("Claro.")
        assertEquals(CarState.SPEAKING, r.session.state)
        assertEquals(listOf("Claro."), r.said)
    }

    @Test fun sentencesAreSpokenInOrderOneAtATime() {
        val r = Rig(); r.ask()
        r.sentence!!("Uno."); r.sentence!!("Dos.")
        assertEquals(listOf("Uno."), r.said)          // la segunda espera a que termine la primera
        r.finishSaying()
        assertEquals(listOf("Uno.", "Dos."), r.said)
    }

    @Test fun returnsToWaitingOnlyAfterTheLastSentenceAndTheEndOfTheReply() {
        val r = Rig(); r.ask()
        r.sentence!!("Uno.")
        r.finishSaying()
        assertEquals(CarState.SPEAKING, r.session.state)  // el hub aún no cierra: puede llegar otra frase
        r.sentence!!("Dos.")
        r.done!!("Uno. Dos.", false)
        assertEquals(CarState.SPEAKING, r.session.state)  // falta leer «Dos.»
        r.finishSaying()
        assertEquals(CarState.WAITING, r.session.state)
        assertEquals(listOf("Uno.", "Dos."), r.said)      // la respuesta completa no se vuelve a leer
    }

    @Test fun listensAgainWhenTheStreamedReplyAsksSomething() {
        val r = Rig(); r.ask()
        r.sentence!!("¿Lo envío?")
        r.done!!("¿Lo envío?", true)
        r.finishSaying()
        assertEquals(CarState.LISTENING, r.session.state)
        assertEquals(2, r.listens)
    }

    @Test fun replyWithoutSentencesIsReadWhole() {
        val r = Rig(); r.ask()
        r.done!!("No llego al hub.", false)
        assertEquals(listOf("No llego al hub."), r.said)
    }

    @Test fun hushDropsTheRestOfTheReply() {
        val r = Rig(); r.ask()
        r.sentence!!("Uno."); r.sentence!!("Dos.")
        r.session.hush()
        r.sentence!!("Tres."); r.done!!("Uno. Dos. Tres.", false)
        r.sayDone[0]()
        assertEquals(listOf("Uno."), r.said)
        assertEquals(CarState.WAITING, r.session.state)
    }
}
