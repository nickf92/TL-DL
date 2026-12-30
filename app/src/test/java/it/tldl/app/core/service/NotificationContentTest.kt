package it.tldl.app.core.service

import it.tldl.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class NotificationContentTest {

    private val resources = RuntimeEnvironment.getApplication().resources

    @Test
    fun `a result shows the source app as title and the transcription as text`() {
        val content = resultContent(resources, TranscriptionState.Success("Ci vediamo alle otto"), "WhatsApp")!!

        assertEquals("Vocale da WhatsApp", content.title)
        assertEquals("Ci vediamo alle otto", content.text)
        assertTrue(content.expandable)
    }

    @Test
    fun `without a known source the title says the transcription is done`() {
        val content = resultContent(resources, TranscriptionState.Success("ciao"), null)!!

        assertEquals("Trascrizione completata", content.title)
    }

    @Test
    fun `an empty transcription says no speech was found`() {
        assertEquals("Nessun parlato riconosciuto", resultContent(resources, TranscriptionState.Success(" "), null)!!.text)
    }

    @Test
    fun `the text can be kept out of the notification`() {
        val content = resultContent(resources, TranscriptionState.Success("Ci vediamo alle otto"), "WhatsApp", showText = false)!!

        assertEquals("Vocale da WhatsApp", content.title)
        assertEquals("Tocca per leggere il testo", content.text)
        assertFalse(content.expandable)
    }

    @Test
    fun `an error shows its message`() {
        val content = resultContent(resources, TranscriptionState.Error(R.string.error_audio_unsupported), "Telegram")!!

        assertEquals("Trascrizione non riuscita", content.title)
        assertEquals("Il telefono non riesce a leggere questo file audio.", content.text)
        assertFalse(content.expandable)
    }

    @Test
    fun `a cancelled request has no result notification`() {
        assertNull(resultContent(resources, TranscriptionState.Cancelled, "WhatsApp"))
        assertNull(resultContent(resources, null, null))
    }

    @Test
    fun `progress keeps a generic title`() {
        assertEquals("Trascrizione in corso", progressContent(resources, TranscriptionState.Decoding)!!.title)
        assertEquals("40%", progressContent(resources, TranscriptionState.Transcribing(40, "testo"))!!.text)
        assertNull(progressContent(resources, TranscriptionState.Success("x")))
    }

    @Test
    fun `known messaging apps are named without asking the system`() {
        assertEquals("WhatsApp", sourceAppLabel("com.whatsapp") { "altro" })
        assertEquals("Telegram", sourceAppLabel("org.telegram.messenger"))
    }

    @Test
    fun `other apps are named by the system when it can`() {
        assertEquals("Registratore", sourceAppLabel("com.example.recorder") { "Registratore" })
        assertNull(sourceAppLabel("com.example.hidden") { null })
    }

    @Test
    fun `the share sheet and this app are not a source`() {
        assertNull(sourceAppLabel("com.android.intentresolver") { "Condividi" })
        assertNull(sourceAppLabel("it.tldl.app.debug") { "TL;DL" })
        assertNull(sourceAppLabel(null))
    }
}
