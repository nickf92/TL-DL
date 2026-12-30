package it.tldl.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import it.tldl.app.ui.theme.getAmoledDarkColorScheme
import it.tldl.app.ui.theme.getLightColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeColorSchemeTest {

    @Test
    fun testAmoledDarkColorSchemeHasPureBlackBackgrounds() {
        val amoledColors = getAmoledDarkColorScheme()
        assertEquals(Color.Black, amoledColors.background)
        assertEquals(Color.Black, amoledColors.surface)
    }

    @Test
    fun `accents are green like the logo and readable`() {
        listOf(getAmoledDarkColorScheme(), getLightColorScheme()).forEach { colors ->
            assertTrue(colors.primary.green > colors.primary.red && colors.primary.green > colors.primary.blue)
            listOf(
                colors.primary to colors.surface,
                colors.primary to colors.surfaceContainerHigh,
                colors.onPrimary to colors.primary,
                colors.onPrimaryContainer to colors.primaryContainer,
                colors.secondary to colors.surface,
                colors.onSecondaryContainer to colors.secondaryContainer,
                colors.onSurfaceVariant to colors.surfaceContainerHigh,
                // The action of a snackbar.
                colors.inversePrimary to colors.inverseSurface,
            ).forEach { (text, background) ->
                assertTrue("$text on $background: ${contrast(text, background)}", contrast(text, background) >= 4.5f)
            }
        }
    }

    /** The WCAG contrast ratio: 4.5 is the minimum for normal text. */
    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }
}
