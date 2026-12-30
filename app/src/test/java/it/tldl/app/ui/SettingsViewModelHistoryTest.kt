package it.tldl.app.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.work.testing.WorkManagerTestInitHelper
import it.tldl.app.core.database.DaoState
import it.tldl.app.core.database.HistoryAvailability
import it.tldl.app.core.database.HistoryRepository
import it.tldl.app.core.database.TranscriptionDao
import it.tldl.app.core.database.TranscriptionEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SettingsViewModelHistoryTest {

    @Test
    fun `fresh install exposes persistent history as disabled`() {
        val application = RuntimeEnvironment.getApplication() as Application
        application.getSharedPreferences("tldl_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        WorkManagerTestInitHelper.initializeTestWorkManager(application)

        val viewModel = SettingsViewModel(application)

        assertFalse(viewModel.isHistoryOptInEnabled.value)
    }

    @Test
    fun `history opt in toggle stays consistent with repository`() {
        val application = RuntimeEnvironment.getApplication() as Application
        application.getSharedPreferences("tldl_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        WorkManagerTestInitHelper.initializeTestWorkManager(application)
        val viewModel = SettingsViewModel(application)
        val repository = HistoryRepository(context = application)

        viewModel.toggleHistoryOptIn(true)

        assertTrue(viewModel.isHistoryOptInEnabled.value)
        assertTrue(repository.isOptInEnabled)

        viewModel.toggleHistoryOptIn(false)

        assertFalse(viewModel.isHistoryOptInEnabled.value)
        assertFalse(repository.isOptInEnabled)
    }

    @Test
    fun `the models are known once the phone has been checked`() {
        val viewModel = newViewModel()

        waitUntil { viewModel.hasActiveSTTModel.value != null }

        assertEquals(false, viewModel.hasActiveSTTModel.value)
        assertEquals(1, viewModel.transcriptionModels.value.count { it.isRecommended })
    }

    @Test
    fun `the list follows deletions by itself`() {
        val viewModel = newViewModel()
        val repository = HistoryRepository.getInstance(RuntimeEnvironment.getApplication())
        repository.clearSessionMemory()
        runBlocking { listOf("uno", "due", "tre").forEach { repository.saveTranscription("Vocale", it) } }
        waitUntil { viewModel.historyItems.value.size == 3 }

        viewModel.deleteHistoryItem(viewModel.historyItems.value.first { it.transcribedText == "due" }.id)
        waitUntil { viewModel.historyItems.value.size == 2 }
        assertEquals(listOf("tre", "uno"), viewModel.historyItems.value.map { it.transcribedText })

        viewModel.clearHistory()
        waitUntil { viewModel.historyItems.value.isEmpty() }
    }

    @Test
    fun `a failed deletion leaves the warning on screen`() {
        val dao = io.mockk.mockk<TranscriptionDao>()
        io.mockk.every { dao.getAllFlow() } returns MutableStateFlow(listOf(TranscriptionEntity(1, "Vocale", "uno")))
        io.mockk.coEvery { dao.clearAll() } throws IllegalStateException("Disco pieno")
        val instance = HistoryRepository::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        instance.set(null, HistoryRepository(daoProvider = { DaoState.Open(dao) }, isOptInEnabled = true))
        try {
            val viewModel = newViewModel()
            viewModel.toggleHistoryOptIn(true)
            waitUntil { viewModel.historyItems.value.size == 1 }

            viewModel.clearHistory()
            waitUntil { viewModel.historyAvailability.value == HistoryAvailability.UNAVAILABLE }

            // Time for a reload, if there were one, to hide it.
            repeat(30) {
                Thread.sleep(10)
                shadowOf(Looper.getMainLooper()).idle()
            }
            assertEquals(HistoryAvailability.UNAVAILABLE, viewModel.historyAvailability.value)
            assertEquals(1, viewModel.historyItems.value.size)
        } finally {
            instance.set(null, null)
        }
    }

    private fun newViewModel(): SettingsViewModel {
        val application = RuntimeEnvironment.getApplication() as Application
        WorkManagerTestInitHelper.initializeTestWorkManager(application)
        return SettingsViewModel(application)
    }

    /** Lets the background reads end and their results reach the main thread. */
    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            assertTrue("Timed out", System.currentTimeMillis() < deadline)
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
