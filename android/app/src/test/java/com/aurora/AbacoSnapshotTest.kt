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
    @Test fun onWithCopyReturnsIt() = assertEquals(true to "{\"v\":1}", AbacoSnapshot.interpret(1, "{\"v\":1}"))
}
