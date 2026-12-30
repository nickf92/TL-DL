package it.tldl.app.core.audio

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class PlaybackInterruptionsTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val audioManager = shadowOf(context.getSystemService(AudioManager::class.java))
    private var interrupted = 0
    private val interruptions = PlaybackInterruptions(context) { interrupted++ }

    private fun unplugHeadphones() {
        context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `unplugging the headphones interrupts only while playing`() {
        unplugHeadphones()
        assertEquals(0, interrupted)

        assertTrue(interruptions.start())
        unplugHeadphones()
        assertEquals(1, interrupted)

        interruptions.stop()
        unplugHeadphones()
        assertEquals(1, interrupted)
    }

    @Test
    fun `a call or another player interrupts, a notification sound does not`() {
        interruptions.start()

        interruptions.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(0, interrupted)
        interruptions.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        interruptions.onFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(2, interrupted)
    }

    @Test
    fun `the other apps can go on once it stops`() {
        interruptions.start()
        interruptions.stop()

        assertNotNull(audioManager.lastAbandonedAudioFocusRequest)
    }

    @Test
    fun `nothing starts when the phone refuses`() {
        audioManager.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)

        assertFalse(interruptions.start())
        unplugHeadphones()
        assertEquals(0, interrupted)
    }
}
