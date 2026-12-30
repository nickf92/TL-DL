package it.tldl.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import it.tldl.app.core.database.DatabaseProvider
import it.tldl.app.core.database.HistoryAvailability
import it.tldl.app.core.database.HistoryRepository
import it.tldl.app.core.service.TranscriptionState
import it.tldl.app.core.session.TranscriptionSessions
import it.tldl.app.core.stt.ModelDownloadWorker
import it.tldl.app.core.stt.ModelManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The parts that need the native libraries, on a real Android: model download, transcription
 * and encrypted history. CI runs it on an emulator with 16 KB pages (.github/workflows/emulator-16kb.yml).
 */
@RunWith(AndroidJUnit4::class)
class SmokeTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun aVoiceMessageIsTranscribedAndSavedInTheEncryptedHistory() = runBlocking {
        val modelId = "whisper-base"
        val download = ModelDownloadWorker.request(modelId, allowMobileData = true)
        val workManager = WorkManager.getInstance(context)
        workManager.enqueueUniqueWork(ModelDownloadWorker.uniqueWorkName(modelId), ExistingWorkPolicy.KEEP, download)
        val downloaded = withTimeout(5 * 60_000L) {
            workManager.getWorkInfoByIdFlow(download.id).first { it?.state?.isFinished == true }
        }
        assertEquals(WorkInfo.State.SUCCEEDED, downloaded?.state)
        ModelManager(context).setSelectedModel(modelId)

        val history = HistoryRepository.getInstance(context)
        history.isOptInEnabled = true

        // FLEURS (CC BY 4.0), it_it test: "Le scene vengono proiettate sulle piramidi e ogni piramide è illuminata."
        val audio = File(context.cacheDir, "input_audio_smoke.ogg")
        instrumentation.context.assets.open("vocale.ogg").use { input -> audio.outputStream().use { input.copyTo(it) } }
        val session = TranscriptionSessions.get(context)
        val id = session.submit { audio }
        val result = withTimeout(3 * 60_000L) { session.observe(id)!!.first { it.isTerminal } }

        assertTrue("$result", result is TranscriptionState.Success)
        val text = (result as TranscriptionState.Success).text
        assertTrue(text, text.contains("piramidi", ignoreCase = true))

        assertEquals(text, history.getRecentTranscriptions().first().transcribedText)
        // Read from the database on disk, not from memory, and not in clear.
        assertEquals(HistoryAvailability.AVAILABLE, history.availability.value)
        val header = context.getDatabasePath(DatabaseProvider.DATABASE_NAME).inputStream().use { input ->
            ByteArray(15).also { input.read(it) }
        }
        assertNotEquals("SQLite format 3", String(header, Charsets.ISO_8859_1))
    }
}
