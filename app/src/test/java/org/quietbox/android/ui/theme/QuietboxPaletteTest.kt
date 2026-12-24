package org.quietbox.android.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietboxPaletteTest {
    @Test
    fun parsesAndFormatsHex() {
        assertEquals(0xF2A7C3, QuietboxPalette.parseHex(" f2a7c3 "))
        assertEquals(0xF2A7C3, QuietboxPalette.parseHex("#F2A7C3"))
        assertEquals("#9BD48A", QuietboxPalette.toHex(QuietboxPalette.DEFAULT_ACCENT_RGB))
        for (bad in listOf("", "#FFF", "#+12345", "nonsense", "#GGGGGG")) {
            assertNull("expected null for $bad", QuietboxPalette.parseHex(bad))
        }
        assertEquals(QuietboxPalette.DEFAULT_ACCENT_RGB, QuietboxPalette.parseOrDefault("nonsense"))
    }

    @Test
    fun maintainsWcagContrastAcrossAnySeed() {
        val seeds = listOf(0x000000, 0xFFFFFF, 0x0000FF, 0xFFFF00, 0xF2A7C3, 0x400010, 0x9BD48A)
        for (seed in seeds) {
            val dark = QuietboxPalette.darkScheme(seed)
            val darkPairs = listOf(
                dark.onPrimary to dark.primary,
                dark.onPrimaryContainer to dark.primaryContainer,
                dark.onSecondaryContainer to dark.secondaryContainer,
                dark.onSurfaceVariant to dark.surfaceContainerHighest,
                dark.primary to dark.surfaceContainer,
            )
            for ((fg, bg) in darkPairs) {
                val ratio = QuietboxPalette.contrastRatio(fg, bg)
                assertTrue("dark seed ${QuietboxPalette.toHex(seed)} contrast $ratio < 4.5", ratio >= 4.5f)
            }

            val light = QuietboxPalette.lightScheme(seed)
            val lightPairs = listOf(
                light.onPrimary to light.primary,
                light.onPrimaryContainer to light.primaryContainer,
                light.onSecondaryContainer to light.secondaryContainer,
                light.onSurface to light.surface,
            )
            for ((fg, bg) in lightPairs) {
                val ratio = QuietboxPalette.contrastRatio(fg, bg)
                assertTrue("light seed ${QuietboxPalette.toHex(seed)} contrast $ratio < 4.5", ratio >= 4.5f)
            }
        }
    }
}
