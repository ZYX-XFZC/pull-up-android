package com.pullup.player

import androidx.compose.ui.graphics.Color
import com.pullup.player.ui.theme.MODE_DARK
import com.pullup.player.ui.theme.MODE_LIGHT
import com.pullup.player.ui.theme.DynamicPullPalette
import com.pullup.player.ui.theme.PullThemeState
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    @Test
    fun `dynamic palette replaces semantic tokens using opaque MD3 surfaces`() {
        val state = PullThemeState(MODE_DARK)
        val palette = DynamicPullPalette(
            background = Color(0xFF101820),
            surface = Color(0xFF202C38),
            surfaceVariant = Color(0xFF2C3A48),
            onBackground = Color(0xFFEAF2F8),
            onSurfaceVariant = Color(0xFFB8C7D4),
            primary = Color(0xFF8DCDFF),
            onPrimary = Color(0xFF00344F),
            secondary = Color(0xFFB8CBDD),
            tertiary = Color(0xFFD4BCEB),
            onSurface = Color(0xFFEAF2F8),
            outline = Color(0xFF8A9AA8),
            outlineVariant = Color(0xFF3D4A56),
            primaryContainer = Color(0xFF1B4963),
            onPrimaryContainer = Color(0xFFCDE7FF),
        )
        state.applyDynamicPalette(palette)

        assertTrue(state.colors.bg == palette.background)
        assertTrue(state.colors.accent == palette.primary)
        assertTrue(state.colors.onAccent == palette.onPrimary)
        assertTrue(state.colors.surface == palette.surface)
        assertTrue(state.colors.surface.alpha == 1f)
        assertTrue(state.colors.accentDim == palette.primaryContainer)
    }

    @Test
    fun `light theme accent and button label remain readable`() {
        val colors = PullThemeState(MODE_LIGHT).colors

        assertTrue("accent text needs 4.5:1 against the page", contrast(colors.accent, colors.bg) >= 4.5)
        assertTrue("button text needs 4.5:1 against its accent fill", contrast(colors.onAccent, colors.accent) >= 4.5)
    }

    @Test
    fun `dark theme button label remains readable`() {
        val colors = PullThemeState(MODE_DARK).colors

        assertTrue("button text needs 4.5:1 against its accent fill", contrast(colors.onAccent, colors.accent) >= 4.5)
        assertTrue("accent-colored labels need 4.5:1 against the page", contrast(colors.accentHi, colors.bg) >= 4.5)
    }

    @Test
    fun `brand palettes keep primary controls readable`() {
        (0..4).forEach { palette ->
            val colors = PullThemeState(MODE_DARK, paletteIndex = palette).colors

            assertTrue(
                "accent label needs 4.5:1 on the page for palette $palette",
                contrast(colors.accentHi, colors.bg) >= 4.5,
            )
            assertTrue(
                "onAccent needs 4.5:1 on its container for palette $palette",
                contrast(colors.onAccent, colors.accent) >= 4.5,
            )
        }
    }

    private fun contrast(foreground: androidx.compose.ui.graphics.Color, background: androidx.compose.ui.graphics.Color): Double {
        val fg = luminance(foreground)
        val bg = luminance(background)
        return (maxOf(fg, bg) + 0.05) / (minOf(fg, bg) + 0.05)
    }

    private fun luminance(color: androidx.compose.ui.graphics.Color): Double {
        fun channel(value: Float): Double {
            val normalized = value.toDouble()
            return if (normalized <= 0.04045) normalized / 12.92 else Math.pow((normalized + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }
}
