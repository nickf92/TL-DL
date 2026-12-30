package it.tldl.app.core.audio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * Real files through the system's decoders: 2 seconds in stereo at 48 kHz, with a 440 Hz tone
 * at half volume on the left and silence on the right.
 */
@RunWith(AndroidJUnit4::class)
class MediaCodecFormatsTest {

    @Test
    fun wavBecomes16kHzMono() = checkTone("stereo48k.wav")

    @Test
    fun aacBecomes16kHzMono() = checkTone("stereo48k.m4a")

    @Test
    fun opusBecomes16kHzMono() = checkTone("stereo48k.ogg")

    private fun checkTone(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File(instrumentation.targetContext.cacheDir, name)
        instrumentation.context.assets.open(name).use { input -> file.outputStream().use { input.copyTo(it) } }

        val pcm = runBlocking { MediaCodecAudioDecoder().decodeToPcm(file) }

        // The codecs may add or drop a few hundredths of a second at the ends.
        assertEquals("seconds", 2.0, pcm.size / 16_000.0, 0.15)
        val middle = pcm.copyOfRange(8_000, 24_000)
        val crossings = (1 until middle.size).count { (middle[it - 1] < 0) != (middle[it] < 0) }
        assertEquals("Hz", 440.0, crossings / 2.0, 5.0)
        // The average of the two channels: half of the left one.
        assertEquals("peak", 0.25, middle.maxOf { abs(it.toInt()) } / 32_768.0, 0.03)
    }
}
