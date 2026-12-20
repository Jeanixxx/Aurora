package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnginePickTest {
    private val google = "com.google.android.tts"
    private val installed = listOf(google, EnginePick.NEURAL)

    @Test fun sinEleccionUsaElPredeterminado() = assertNull(EnginePick.chosen(null, installed))

    @Test fun usaElElegidoSiSigueInstalado() = assertEquals(EnginePick.NEURAL, EnginePick.chosen(EnginePick.NEURAL, installed))

    @Test fun siElElegidoSeDesinstaloVuelveAlPredeterminado() = assertNull(EnginePick.chosen(EnginePick.NEURAL, listOf(google)))

    @Test fun siguienteRecorreLosMotoresYTerminaEnElPredeterminado() {
        assertEquals(google, EnginePick.next(null, installed))
        assertEquals(EnginePick.NEURAL, EnginePick.next(google, installed))
        assertNull(EnginePick.next(EnginePick.NEURAL, installed))
        assertEquals(google, EnginePick.next("ya.no.existe", installed))
        assertNull(EnginePick.next(null, emptyList()))
    }
}
