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
            // 0.24: la auditoría de contraste de la interfaz nueva (sección 4.3 del documento)
            "mist/tinte lila" to (Palette.mist to Palette.tint(Palette.lilac)), "mist/tinte menta" to (Palette.mist to Palette.tint(Palette.mint)),
            "mist/tinte rosa" to (Palette.mist to Palette.tint(Palette.rose)), "mist/tinte durazno" to (Palette.mist to Palette.tint(Palette.peach)),
            "ink/tinte lila" to (Palette.ink to Palette.tint(Palette.lilac)), "ink/tinte rosa" to (Palette.ink to Palette.tint(Palette.rose)),
            "lilacInk/surface" to (Palette.lilacInk to surface), "lilacInk/paper" to (Palette.lilacInk to Palette.paper),
            "onAccent/menta" to (Palette.onAccent to Palette.mint), "onAccent/rosa" to (Palette.onAccent to Palette.rose),
            "onAccent/lila" to (Palette.onAccent to Palette.lilac), "badText/surface" to (Palette.badText to surface),
        )
        for ((name, p) in pairs) {
            val r = Contrast.ratio(p.first, p.second)
            assertTrue("${if (dark) "oscuro" else "claro"} $name tiene contraste $r (mínimo 4.5)", r >= 4.5)
        }
    }

    @Test fun lightThemeTextIsReadable() = check(false)
    @Test fun darkThemeTextIsReadable() = check(true)

    @Test fun blendMixesChannels() {
        org.junit.Assert.assertEquals(0xFF808080.toInt(), Palette.blend(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0.5f))
        org.junit.Assert.assertEquals(0xFFFFFFFF.toInt(), Palette.blend(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 1f))
        org.junit.Assert.assertEquals(0xFF000000.toInt(), Palette.blend(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0f))
    }

    @Test fun themesAreActuallyDifferent() {
        Palette.apply(false); val light = Palette.paper
        Palette.apply(true); val dark = Palette.paper
        assertTrue(light != dark)
    }
}
