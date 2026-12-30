package it.tldl.app.core.session

import android.content.ComponentCallbacks2
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineMemoryTest {

    @Test
    fun `closing the sheet keeps the model for the next voice message`() {
        assertFalse(isMemoryNeeded(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
    }

    @Test
    @Suppress("DEPRECATION")
    fun `the model leaves when the system needs memory`() {
        assertTrue(isMemoryNeeded(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertTrue(isMemoryNeeded(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
    }
}
