package it.tldl.app.ui

import it.tldl.app.R
import it.tldl.app.core.service.ErrorReason
import it.tldl.app.core.service.TranscriptionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetUiStateTest {

    @Test
    fun `a queued request waits`() {
        assertEquals(SheetUiState.Waiting, sheetUiState(TranscriptionState.Queued))
        assertEquals(SheetUiState.Waiting, sheetUiState(TranscriptionState.Idle))
    }

    @Test
    fun `decoding and loading the model have no progress to show`() {
        assertEquals(SheetUiState.Preparing, sheetUiState(TranscriptionState.Decoding))
        assertEquals(SheetUiState.Preparing, sheetUiState(TranscriptionState.Transcribing(10, "")))
    }

    @Test
    fun `transcribing shows the percent and the text so far`() {
        assertEquals(
            SheetUiState.Transcribing(42, "Ciao a tutti"),
            sheetUiState(TranscriptionState.Transcribing(42, " Ciao a tutti "))
        )
        assertEquals(SheetUiState.Transcribing(20, ""), sheetUiState(TranscriptionState.Transcribing(20, "")))
    }

    @Test
    fun `a result with text is done`() {
        assertEquals(SheetUiState.Done("Ciao"), sheetUiState(TranscriptionState.Success("Ciao\n")))
    }

    @Test
    fun `a result without speech is not a text to copy`() {
        assertEquals(SheetUiState.NoSpeech, sheetUiState(TranscriptionState.Success("  ")))
    }

    @Test
    fun `a missing model leads to the model choice`() {
        assertEquals(
            SheetUiState.NoModel,
            sheetUiState(TranscriptionState.Error(R.string.error_no_model, ErrorReason.NO_MODEL))
        )
    }

    @Test
    fun `other errors show their message, not as a transcription`() {
        assertEquals(
            SheetUiState.Failed(R.string.error_audio_unreadable, canRetry = false),
            sheetUiState(TranscriptionState.Error(R.string.error_audio_unreadable, ErrorReason.UNREADABLE_AUDIO))
        )
        assertEquals(
            SheetUiState.Failed(R.string.error_transcription, canRetry = true),
            sheetUiState(TranscriptionState.Error(R.string.error_transcription))
        )
    }

    @Test
    fun `a cancelled request says so`() {
        assertEquals(SheetUiState.Cancelled, sheetUiState(TranscriptionState.Cancelled))
    }

    @Test
    fun `only results are final`() {
        assertFalse(SheetUiState.Waiting.isFinal)
        assertFalse(SheetUiState.Preparing.isFinal)
        assertFalse(SheetUiState.Transcribing(50, "").isFinal)
        assertTrue(SheetUiState.Done("x").isFinal)
        assertTrue(SheetUiState.NoSpeech.isFinal)
        assertTrue(SheetUiState.NoModel.isFinal)
        assertTrue(SheetUiState.Failed(R.string.error_transcription).isFinal)
        assertTrue(SheetUiState.Cancelled.isFinal)
    }
}
