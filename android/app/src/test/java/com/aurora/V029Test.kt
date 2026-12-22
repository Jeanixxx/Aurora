package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.29: oído propio (qué oído usa, cuándo terminaste de hablar, limpiar lo que entiende Whisper) y lo anotado a la vista. */
class V029Test {
    // ---- qué oído

    @Test fun withInternetAutoUsesGoogle() {
        assertEquals(Ear.GOOGLE_ONLINE, EarRoute.first(EarMode.AUTO, online = true, ownReady = true))
    }

    @Test fun withoutInternetAutoUsesItsOwnEarWhenDownloaded() {
        assertEquals(Ear.OWN, EarRoute.first(EarMode.AUTO, online = false, ownReady = true))
        assertEquals(Ear.GOOGLE_OFFLINE, EarRoute.first(EarMode.AUTO, online = false, ownReady = false))
    }

    @Test fun alwaysOwnFallsBackToGoogleUntilItIsDownloaded() {
        assertEquals(Ear.OWN, EarRoute.first(EarMode.OWN, online = true, ownReady = true))
        assertEquals(Ear.GOOGLE_ONLINE, EarRoute.first(EarMode.OWN, online = true, ownReady = false))
    }

    @Test fun alwaysGoogleNeverUsesTheOwnEar() {
        assertEquals(Ear.GOOGLE_OFFLINE, EarRoute.first(EarMode.GOOGLE, online = false, ownReady = true))
        assertEquals(Ear.GOOGLE_ONLINE, EarRoute.afterGoogleFailed(EarMode.GOOGLE, online = false, ownReady = true, triedOther = false))
        assertNull(EarRoute.afterGoogleFailed(EarMode.GOOGLE, online = false, ownReady = true, triedOther = true))
    }

    @Test fun whenGoogleFailsTheOwnEarTakesOver() {
        assertEquals(Ear.OWN, EarRoute.afterGoogleFailed(EarMode.AUTO, online = true, ownReady = true, triedOther = false))
        assertEquals(Ear.GOOGLE_OFFLINE, EarRoute.afterGoogleFailed(EarMode.AUTO, online = true, ownReady = false, triedOther = false))
        assertNull(EarRoute.afterGoogleFailed(EarMode.AUTO, online = true, ownReady = false, triedOther = true))
    }

    @Test fun modesCycleAndParse() {
        assertEquals(EarMode.OWN, EarRoute.next(EarMode.AUTO))
        assertEquals(EarMode.GOOGLE, EarRoute.next(EarMode.OWN))
        assertEquals(EarMode.AUTO, EarRoute.next(EarMode.GOOGLE))
        assertEquals(EarMode.AUTO, EarRoute.parse(null))
        assertEquals(EarMode.AUTO, EarRoute.parse("otra cosa"))
        EarMode.values().forEach { assertEquals(it, EarRoute.parse(it.name)) }
        assertTrue(EarMode.values().map(EarRoute::label).toSet().size == 3)
    }

    // ---- cuándo terminaste de hablar (ventanas de 32 ms)

    private fun run(gate: UtteranceGate, vararg parts: Pair<Boolean, Int>): UtteranceGate.Step {
        var step = UtteranceGate.Step.WAITING
        for ((speech, ms) in parts) { var left = ms; while (left > 0) { step = gate.feed(speech, 32); left -= 32 } }
        return step
    }

    @Test fun silenceOnlyEndsWithNothing() {
        assertEquals(UtteranceGate.Step.NOTHING, run(UtteranceGate(), false to 7100))
    }

    @Test fun aPhraseThenSilenceEnds() {
        val g = UtteranceGate()
        assertEquals(UtteranceGate.Step.SPEAKING, run(g, false to 500, true to 1500))
        assertEquals(UtteranceGate.Step.SPEAKING, run(g, false to 900))   // una pausa para pensar no corta
        assertEquals(UtteranceGate.Step.SPEAKING, run(g, true to 800))
        assertEquals(UtteranceGate.Step.ENDED, run(g, false to 1300))
        assertTrue(g.spokenMs in 3100..3400)   // el silencio del final no cuenta
    }

    @Test fun aClickIsNotSpeech() {
        val g = UtteranceGate()
        assertEquals(UtteranceGate.Step.WAITING, run(g, true to 96, false to 2000))
        assertEquals(UtteranceGate.Step.NOTHING, run(g, false to 5100))
    }

    @Test fun aVeryLongPhraseIsCutAtTheLimit() {
        assertEquals(UtteranceGate.Step.ENDED, run(UtteranceGate(maxSpeechMs = 3000), true to 3200))
    }

    @Test fun afterTheEndNothingChanges() {
        val g = UtteranceGate()
        run(g, true to 600, false to 1300)
        assertEquals(UtteranceGate.Step.ENDED, g.feed(true, 32))
    }

    // ---- lo que entiende Whisper

    @Test fun whisperTextIsCleaned() {
        assertEquals("Agrega leche a compras.", WhisperText.clean("  Agrega leche a compras.  "))
        assertEquals("Llama a mamá.", WhisperText.clean("[Música] Llama a mamá. (risas)"))
        assertNull(WhisperText.clean("Subtítulos realizados por la comunidad de Amara.org"))
        assertNull(WhisperText.clean("¡Gracias por ver!"))
        assertNull(WhisperText.clean(" ... "))
        assertNull(WhisperText.clean("[Música]"))
        assertNull(WhisperText.clean(null))
        assertEquals("Recuérdame a las 5.", WhisperText.clean("Recuérdame a las 5. Subtítulos realizados por la comunidad de Amara.org"))
    }

    // ---- lo anotado a la vista

    private val today = "2026-12-22"
    private val state = AgendaState(listOf(
        Item(1, Item.Kind.REMINDER, "Pagar la luz", "2026-12-23", "17:00"),
        Item(2, Item.Kind.TASK, "Ordenar la bodega"),
        Item(3, Item.Kind.TASK, "tortilla", list = "compras", qty = "2 kg"),
        Item(4, Item.Kind.TASK, "Revisar el variador", today, "10:30"),
    ), listOf(Note(9, "K2 terminó a las 17:03")), loaded = true)

    @Test fun receiptsSayWhatWasNotedWithItsDay() {
        val lines = Receipt.lines(listOf(UiOp("added", "reminder", 1), UiOp("added", "task", 3), UiOp("added", "note", 9)), state, today)
        assertEquals(listOf("r1", "t3", "n9"), lines.map { it.key })
        assertEquals(ReceiptLine("r1", "Anotado", "Recordatorio", "Pagar la luz", "Mañana · 17:00", Tone.REMINDER), lines[0])
        assertEquals("Compra", lines[1].kind)
        assertEquals("tortilla · 2 kg", lines[1].title)
        assertEquals("Nota", lines[2].kind)
        assertNull(lines[2].tone)
    }

    @Test fun receiptsKeepTheLastOperationAndSkipWhatIsGone() {
        val lines = Receipt.lines(listOf(UiOp("added", "task", 4), UiOp("done", "task", 4), UiOp("deleted", "task", 2),
                                         UiOp("added", "reminder", 77)), state, today)
        assertEquals(1, lines.size)
        assertEquals("Hecho", lines[0].verb)
        assertEquals("Hoy · 10:30", lines[0].whenText)
    }

    @Test fun receiptsAreAtMostThree() {
        val ops = listOf(UiOp("added", "reminder", 1), UiOp("added", "task", 2), UiOp("added", "task", 3), UiOp("added", "task", 4))
        assertEquals(Receipt.MAX, Receipt.lines(ops, state, today).size)
    }

    @Test fun whenTextLooksLikeTheAgenda() {
        assertNull(Receipt.whenText(Item(2, Item.Kind.TASK, "x"), today))
        assertEquals("Hoy", Receipt.whenText(Item(2, Item.Kind.TASK, "x", today), today))
        assertEquals("vie 25 dic · 11:00", Receipt.whenText(Item(2, Item.Kind.REMINDER, "x", "2026-12-25", "11:00"), today))
    }

    @Test fun receiptsReadWellAloud() {
        val l = ReceiptLine("r1", "Anotado", "Recordatorio", "Pagar la luz", "Mañana · 17:00", Tone.REMINDER)
        assertEquals("Anotado. Recordatorio: Pagar la luz, Mañana, 17:00", Receipt.spoken(l))
    }
}
