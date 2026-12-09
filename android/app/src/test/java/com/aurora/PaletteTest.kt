package com.aurora

import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteTest {
    @After fun reset() = Palette.apply(false)

    private fun check(dark: Boolean) {
        Palette.apply(dark)
        val surface = Palette.surface
        val pairs = listOf(
            "ink/paper" to (Palette.ink to Palette.paper), "ink/dawn" to (Palette.ink to Palette.dawn),
            "mist/paper" to (Palette.mist to Palette.paper), "mist/dawn" to (Palette.mist to Palette.dawn),
            "ink/bubble" to (Palette.ink to Palette.bubble), "ink/surface" to (Palette.ink to surface),
            "mist/surface" to (Palette.mist to surface), "warn/paper" to (Palette.warnText to Palette.paper),
            "warn/dawn" to (Palette.warnText to Palette.dawn), "bad/paper" to (Palette.badText to Palette.paper),
            "bad/dawn" to (Palette.badText to Palette.dawn), "onInk/ink" to (Palette.onInk to Palette.ink),
        )
        for ((name, p) in pairs) {
            val r = Contrast.ratio(p.first, p.second)
            assertTrue("${if (dark) "oscuro" else "claro"} $name tiene contraste $r (mínimo 4.5)", r >= 4.5)
        }
    }

    @Test fun lightThemeTextIsReadable() = check(false)
    @Test fun darkThemeTextIsReadable() = check(true)

    @Test fun themesAreActuallyDifferent() {
        Palette.apply(false); val light = Palette.paper
        Palette.apply(true); val dark = Palette.paper
        assertTrue(light != dark)
    }
}
