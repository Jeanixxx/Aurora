package com.aurora

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

/**
 * Miles de secuencias aleatorias de eventos (palabra, texto, frases en vivo, cierre, fin de cada frase hablada,
 * toques, apagar y encender; desde 0.33 también el botón y los audífonos que se van) en cualquier orden. Busca dos fallos: hablar dos cosas a la vez y quedarse trabada
 * en «pensando» o «hablando» cuando ya no queda nada pendiente.
 */
class CarSessionFuzzTest {
    private class World(val seed: Int) {
        val rnd = Random(seed)
        val log = mutableListOf<String>()
        var wakeCb: (() -> Unit)? = null
        var onText: ((String?) -> Unit)? = null
        var onError: ((String) -> Unit)? = null
        var sentence: ((String) -> Unit)? = null
        var done: ((String, Boolean) -> Unit)? = null
        val sayDone = ArrayDeque<() -> Unit>()
        var ruta: (() -> Unit)? = null
        var speakingNow = 0
        var maxSpeaking = 0
        val session = CarSession(
            object : WakeEngine { override fun start(onWake: () -> Unit) { wakeCb = onWake }; override fun stop() { wakeCb = null } },
            object : SpeechInput {
                override fun listen(onText: (String?) -> Unit, onError: (String) -> Unit) { this@World.onText = onText; this@World.onError = onError }
                override fun cancel() { onText = null; onError = null }
            },
            object : HubPort {
                override fun ask(text: String, done: (String, Boolean) -> Unit) { this@World.done = done }
                override fun askStreaming(text: String, onSentence: (String) -> Unit, done: (String, Boolean) -> Unit) {
                    sentence = onSentence; this@World.done = done
                }
            },
            object : Speaker {
                override fun say(text: String, done: () -> Unit) {
                    speakingNow++; maxSpeaking = maxOf(maxSpeaking, speakingNow)
                    sayDone.addLast { speakingNow--; done() }
                }
                override fun stop() { /* un Speaker real corta y ya no llama a done */ sayDone.clear(); speakingNow = 0 }
            },
            object : AudioFocusPort { override fun acquire() {}; override fun release() {} },
            object : Cue { override fun beep() {} },
            object : RutaMic {   // 0.33: a veces al instante (el teléfono), a veces tarda (los audífonos)
                override fun abre(listo: () -> Unit) { if (rnd.nextBoolean()) listo() else ruta = listo }
                override fun cierra() { ruta = null }
            },
            { if (seed % 2 == 0) 5000L else 0L },   // 0.35: la mitad de las veces se queda escuchando después de contestar
        ) { log += it.name }

        fun step() {
            when (rnd.nextInt(15)) {
                0 -> wakeCb?.invoke()
                1 -> onText?.invoke(if (rnd.nextBoolean()) "hola" else null)
                2 -> onError?.invoke("no te oí")
                3, 4 -> sentence?.invoke("Frase ${rnd.nextInt(100)}.")
                5 -> done?.invoke("Respuesta.", rnd.nextInt(4) == 0)
                6, 7, 8 -> sayDone.removeFirstOrNull()?.invoke()
                9 -> session.hush()
                10 -> if (rnd.nextInt(6) == 0) session.stop()
                11 -> if (session.state == CarState.STOPPED) session.start() else session.greet("Buenos días.")
                12, 13 -> ruta?.invoke()
                14 -> if (rnd.nextInt(5) == 0) session.sinAudifonos() else session.press()
            }
        }

        /** Entrega todo lo que el mundo aún debe (micrófono listo, cierre del hub y fin de cada frase) sin nuevos eventos del usuario. */
        fun drain() {
            repeat(200) {
                val abre = ruta; ruta = null; abre?.invoke()   // el micrófono de los audífonos siempre termina por abrir (RutaAudifonos)
                done?.let { d -> done = null; d("Respuesta.", false) }
                val fin = sayDone.removeFirstOrNull()
                if (fin == null && abre == null && ruta == null) return   // el cierre pudo abrir otra vez el micrófono
                fin?.invoke()
            }
        }
    }

    @Test fun neverTalksOverItselfNorGetsStuck() {
        for (seed in 0 until 3000) {
            val w = World(seed)
            w.session.start()
            try {
                repeat(60) { w.step() }
                w.drain()
            } catch (e: Exception) {
                fail("semilla $seed: excepción $e tras ${w.log.takeLast(8)}")
            }
            assertTrue("semilla $seed: habló dos cosas a la vez", w.maxSpeaking <= 1)
            val s = w.session.state
            assertTrue("semilla $seed: trabada en $s tras ${w.log.takeLast(8)}", s != CarState.THINKING && s != CarState.SPEAKING)
        }
    }
}
