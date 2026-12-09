package dev.fexed.onthisday

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class AppColorsTest {
    @Test fun lightThemeHasReadableComponentColors() = checkContrast(LightColors)

    @Test fun darkThemeHasReadableComponentColors() = checkContrast(DarkColors)

    private fun checkContrast(colors: ColorScheme) {
        val textPairs = listOf(
            colors.onSurface to colors.surface,
            colors.onSurfaceVariant to colors.surface,
            colors.primary to colors.surface,
            colors.onSurface to colors.surfaceVariant,
            colors.onSurfaceVariant to colors.surfaceVariant,
            colors.primary to colors.surfaceVariant,
            colors.onSurface to colors.surfaceContainerHigh,
            colors.onSurfaceVariant to colors.surfaceContainerHigh,
            colors.primary to colors.surfaceContainerHigh,
            colors.onPrimary to colors.primary,
            colors.onPrimaryContainer to colors.primaryContainer
        )
        textPairs.forEach { (foreground, background) ->
            val ratio = contrast(foreground, background)
            assertTrue("Text contrast $ratio is below 4.5", ratio >= 4.5)
        }
        val outlineContrast = contrast(colors.outline, colors.surfaceVariant)
        assertTrue("Control outline contrast $outlineContrast is below 3", outlineContrast >= 3)
    }

    private fun contrast(first: Color, second: Color): Double {
        val firstLuminance = first.luminance().toDouble()
        val secondLuminance = second.luminance().toDouble()
        return (maxOf(firstLuminance, secondLuminance) + 0.05) /
            (minOf(firstLuminance, secondLuminance) + 0.05)
    }
}
