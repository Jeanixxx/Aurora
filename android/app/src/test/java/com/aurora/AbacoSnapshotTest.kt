package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class AbacoSnapshotTest {
    @Test fun noAnswerMeansNotInstalled() = assertEquals(false to "no_instalada", AbacoSnapshot.interpret(null, null))
    @Test fun sharingOffIsReportedAsOff() = assertEquals(false to "apagada", AbacoSnapshot.interpret(0, "{}"))
    @Test fun onButNoCopyYetIsEmpty() {
        assertEquals(false to "vacia", AbacoSnapshot.interpret(1, ""))
        assertEquals(false to "vacia", AbacoSnapshot.interpret(1, null))
    }
    @Test fun panelTextMatchesEachSituation() {
        assertEquals(AbacoSnapshot.Tone.ON, AbacoSnapshot.status(true, "{}").first)
        assertEquals(AbacoSnapshot.Tone.OFF, AbacoSnapshot.status(false, "no_instalada").first)
        val off = AbacoSnapshot.status(false, "apagada")
        assertEquals(AbacoSnapshot.Tone.WARN, off.first)
        assertEquals(true, off.second.contains("Compartir con Aurora"))
        assertEquals(AbacoSnapshot.Tone.WARN, AbacoSnapshot.status(false, "vacia").first)
    }
    @Test fun onWithCopyReturnsIt() = assertEquals(true to "{\"v\":1}", AbacoSnapshot.interpret(1, "{\"v\":1}"))
}
