package it.tldl.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SheetTitleTest {

    private val resources = RuntimeEnvironment.getApplication().resources

    @Test
    fun `the title names the app the audio came from`() {
        assertEquals("Vocale da WhatsApp", sheetTitle(resources, "WhatsApp"))
        assertEquals("Vocale da Telegram", sheetTitle(resources, "Telegram"))
    }

    @Test
    fun `an unknown source gives a plain title`() {
        assertEquals("Vocale", sheetTitle(resources, null))
        assertEquals("Vocale", sheetTitle(resources, " "))
    }
}
