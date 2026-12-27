package app.goaltracker.core

import kotlin.test.*

class PaletteTest {
    // The accents on offer, and colours a wallpaper may bring.
    private val colors = Accent.entries.map { it.color } + listOf(0x000000, 0xFFFFFF, 0x0000FF, 0xFF0000, 0x00FF00, 0x808080, 0x3B0A45, 0xFFFF00)

    @Test fun `every text can be read in every theme and colour`() {
        for (dark in listOf(false, true)) for (c in colors) {
            val p = Palette(dark, c)
            fun ok(what: String, text: Int, ground: Int, enough: Double = 4.5) = Palette.contrast(text, ground).let { assertTrue(it >= enough, "$what: %.2f, dark=$dark, accent=%06X, %06X on %06X".format(it, c, text, ground)) }
            for ((n, g) in listOf("paper" to p.paper, "card" to p.card, "pale" to p.pale, "accent" to p.accent, "cream" to p.cream, "fixed" to p.fixed)) ok("ink on $n", p.ink, g)
            for ((n, g) in listOf("paper" to p.paper, "card" to p.card, "pale" to p.pale, "cream" to p.cream)) ok("muted on $n", p.muted, g)
            ok("on ink", p.onInk, p.ink); ok("on red", p.onInk, p.red); ok("red", p.red, p.paper); ok("red on rose", p.red, p.rose, 4.0); ok("on rose", p.onRose, p.rose); ok("ink on rose", p.ink, p.rose); ok("on sleep", p.onSleep, p.sleep)
            ok("undo", if (dark) p.accent else p.vivid, p.ink)
            for (t in p.tones) { ok("goal", t.text, t.fill); ok("goal tag", t.text, p.card); ok("goal bar", t.dot, p.paper, 2.9) }
        }
    }

    @Test fun `the light yellow look is the one people know`() {
        val p = Palette(false, Accent.YELLOW.color)
        assertEquals(0xFFC21A, p.accent); assertEquals(0xFFC21A, p.vivid); assertEquals(0xFFFFFF, p.paper); assertEquals(0x17150E, p.ink)
        assertEquals(0xFFF7E1, p.cream)
    }

    @Test fun `mixing and contrast`() {
        assertEquals(0x808080, Palette.blend(0xFFFFFF, 0x000000, .5)); assertEquals(0x123456, Palette.blend(0x123456, 0, 1.0))
        assertEquals(21.0, Palette.contrast(0, 0xFFFFFF), .01); assertEquals(1.0, Palette.contrast(0x777777, 0x777777), .001)
    }
}
