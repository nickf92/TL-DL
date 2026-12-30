package it.tldl.app.ui

import it.tldl.app.ui.theme.Appearance
import it.tldl.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class AppearanceTest {

    private val app = RuntimeEnvironment.getApplication()

    @Test
    fun `follows the phone until the user chooses`() {
        val appearance = Appearance(app)

        assertEquals(ThemeMode.SYSTEM, appearance.themeMode.value)
        assertTrue(appearance.usesPhoneColors.value)
    }

    @Test
    fun `the choices are still there at the next start`() {
        Appearance(app).apply {
            setThemeMode(ThemeMode.DARK)
            setUsesPhoneColors(false)
        }

        val restarted = Appearance(app)
        assertEquals(ThemeMode.DARK, restarted.themeMode.value)
        assertFalse(restarted.usesPhoneColors.value)
    }

    @Test
    fun `a chosen theme wins over the phone's`() {
        assertEquals(listOf(false, true), listOf(false, true).map(ThemeMode.SYSTEM::isDark))
        assertEquals(listOf(false, false), listOf(false, true).map(ThemeMode.LIGHT::isDark))
        assertEquals(listOf(true, true), listOf(false, true).map(ThemeMode.DARK::isDark))
    }
}
