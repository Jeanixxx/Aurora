package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AtomicWriteTest {
    private fun tmp() = Files.createTempDirectory("aw").toFile()

    @Test fun aFailedCopyLeavesTheOldFileUntouched() {
        val f = File(tmp(), "aurora.ppn").apply { writeText("viejo") }
        runCatching { AtomicWrite.file(f) { it.write("nue".toByteArray()); throw RuntimeException("la app murió") } }
        assertEquals("viejo", f.readText())
        assertFalse(File(f.parentFile, "aurora.ppn.part").exists())
    }

    @Test fun aGoodCopyReplacesIt() {
        val f = File(tmp(), "aurora.ppn").apply { writeText("viejo") }
        AtomicWrite.file(f) { it.write("nuevo".toByteArray()) }
        assertEquals("nuevo", f.readText())
    }

    @Test fun anEmptyCopyIsRejected() {
        val f = File(tmp(), "aurora.ppn")
        assertTrue(runCatching { AtomicWrite.file(f) { } }.isFailure)
        assertFalse(f.exists())
    }

    @Test fun aHalfExtractedFolderNeverLooksReady() {
        val d = File(tmp(), "vosk-es")
        runCatching {
            AtomicWrite.dir(d, { p -> File(p, "am").mkdirs(); File(p, "am/final.mdl").writeText("x"); throw RuntimeException("cortado") },
                { true })
        }
        assertFalse(File(d, "am/final.mdl").exists())
        AtomicWrite.dir(d, { p -> File(p, "am").mkdirs(); File(p, "am/final.mdl").writeText("x"); File(p, "conf").mkdirs() },
            { p -> File(p, "conf").exists() })
        assertTrue(File(d, "am/final.mdl").exists())
    }
}
