package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveTextTest {
    @Test fun unaFraseSeMuestraTodaComoNueva() {
        val s = LiveText.render(listOf("Hola, señor."))
        assertEquals("Hola, señor.", s.text)
        assertEquals(0, s.newestStart)
    }

    @Test fun laFraseNuevaVaDespuesDeLoYaDicho() {
        val s = LiveText.render(listOf("Hola, señor.", "Hoy tiene tres cosas."))
        assertEquals("Hola, señor.\nHoy tiene tres cosas.", s.text)
        assertEquals("Hoy tiene tres cosas.", s.text.substring(s.newestStart))
    }

    @Test fun unaFraseLargaSeParteEnRenglonesYTodosQuedanComoNuevos() {
        val largo = "Mañana a las nueve tiene la junta de mantenimiento, y a las doce y media la revisión del compresor de la línea dos."
        val s = LiveText.render(listOf("Listo.", largo))
        assertEquals(LyricsText.lines(largo).joinToString("\n"), s.text.substring(s.newestStart))
        assertEquals("Listo.", s.text.substring(0, s.newestStart).trim())
    }

    @Test fun sinFrasesNoHayTexto() {
        val s = LiveText.render(emptyList())
        assertEquals("", s.text)
        assertEquals(0, s.newestStart)
    }
}
