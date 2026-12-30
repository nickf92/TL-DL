package it.tldl.app.core.database

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
class HistoryRepositoryTest {

    @Test
    fun `new repository keeps persistent history disabled by default`() {
        val repo = HistoryRepository()

        assertFalse(repo.isOptInEnabled)
    }

    @Test
    fun `fresh install keeps persistent history disabled`() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("tldl_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        val repo = HistoryRepository(context = context)

        assertFalse(repo.isOptInEnabled)
    }

    @Test
    fun testHistoryRepositorySavesInSessionMemoryByDefault() = runTest {
        val repo = HistoryRepository(isOptInEnabled = false)
        repo.saveTranscription("audio_1.m4a", "Testo trascritto di prova")

        val recent = repo.getRecentTranscriptions()
        assertEquals(1, recent.size)
        assertEquals("audio_1.m4a", recent[0].fileName)
        assertEquals("Testo trascritto di prova", recent[0].transcribedText)
    }

    @Test
    fun testHistoryRepositoryClearsSessionMemory() = runTest {
        val repo = HistoryRepository(isOptInEnabled = false)
        repo.saveTranscription("audio_2.mp3", "Trascrizione 2")
        repo.clearSessionMemory()

        val recent = repo.getRecentTranscriptions()
        assertTrue(recent.isEmpty())
    }

    @Test
    fun `session transcriptions have distinct identities and delete independently`() = runTest {
        val repo = HistoryRepository(isOptInEnabled = false)
        repo.saveTranscription("first.m4a", "Prima")
        repo.saveTranscription("second.m4a", "Seconda")

        val saved = repo.getRecentTranscriptions()
        assertNotEquals(saved[0].id, saved[1].id)

        repo.deleteTranscription(saved[1].id)

        val remaining = repo.getRecentTranscriptions()
        assertEquals(listOf("second.m4a"), remaining.map { it.fileName })
    }

    @Test
    fun `database is never opened while persistent history is disabled`() = runTest {
        var opened = 0
        val repo = HistoryRepository(daoProvider = { opened++; DaoState.KeyLost }, isOptInEnabled = false)

        repo.saveTranscription("audio.m4a", "Testo")
        repo.getRecentTranscriptions()
        repo.getHistoryFlow()
        repo.deleteTranscription(-1L)
        repo.clearAllTranscriptions()

        assertEquals(0, opened)
    }

    @Test
    fun `database is opened once when persistent history is enabled`() = runTest {
        var opened = 0
        val dao = io.mockk.mockk<TranscriptionDao>(relaxed = true)
        val repo = HistoryRepository(daoProvider = { opened++; DaoState.Open(dao) }, isOptInEnabled = true)

        repo.saveTranscription("audio.m4a", "Testo")
        repo.getRecentTranscriptions()

        assertEquals(1, opened)
        assertEquals(HistoryAvailability.AVAILABLE, repo.availability.value)
    }

    @Test
    fun `an unavailable database is tried again on the next access`() = runTest {
        var opened = 0
        val dao = io.mockk.mockk<TranscriptionDao>(relaxed = true)
        val repo = HistoryRepository(
            daoProvider = {
                opened++
                if (opened == 1) DaoState.Unavailable(IllegalStateException("KeyStore occupato")) else DaoState.Open(dao)
            },
            isOptInEnabled = true
        )

        repo.getRecentTranscriptions()
        assertEquals(HistoryAvailability.UNAVAILABLE, repo.availability.value)

        repo.saveTranscription("audio.m4a", "Testo")

        assertEquals(2, opened)
        assertEquals(HistoryAvailability.AVAILABLE, repo.availability.value)
        io.mockk.coVerify(exactly = 1) { dao.insert(any()) }
    }

    @Test
    fun `a lost key is reported apart from an empty history`() = runTest {
        val repo = HistoryRepository(daoProvider = { DaoState.KeyLost }, isOptInEnabled = true)

        val items = repo.getRecentTranscriptions()

        assertTrue(items.isEmpty())
        assertEquals(HistoryAvailability.KEY_LOST, repo.availability.value)
    }

    @Test
    fun `reset deletes the store and the next access opens a new one`() = runTest {
        var reset = 0
        var lost = true
        val dao = io.mockk.mockk<TranscriptionDao>(relaxed = true)
        val repo = HistoryRepository(
            daoProvider = { if (lost) DaoState.KeyLost else DaoState.Open(dao) },
            isOptInEnabled = true,
            resetStore = { reset++; lost = false }
        )
        repo.getRecentTranscriptions()

        repo.resetPersistentHistory()
        repo.saveTranscription("audio.m4a", "Testo")

        assertEquals(1, reset)
        assertEquals(HistoryAvailability.AVAILABLE, repo.availability.value)
        io.mockk.coVerify(exactly = 1) { dao.insert(any()) }
    }

    @Test
    fun `turning history off can delete the saved transcriptions and their key`() = runTest {
        var reset = 0
        val repo = HistoryRepository(
            daoProvider = { DaoState.Open(io.mockk.mockk(relaxed = true)) },
            isOptInEnabled = true,
            resetStore = { reset++ },
            savedStoreExists = { reset == 0 }
        )
        assertTrue(repo.hasSavedHistory())

        repo.disablePersistentHistory(deleteSaved = true)

        assertFalse(repo.isOptInEnabled)
        assertEquals(1, reset)
        assertFalse(repo.hasSavedHistory())
    }

    @Test
    fun `turning history off can keep the saved transcriptions hidden`() = runTest {
        var reset = 0
        val dao = io.mockk.mockk<TranscriptionDao>(relaxed = true)
        val repo = HistoryRepository(
            daoProvider = { DaoState.Open(dao) },
            isOptInEnabled = true,
            resetStore = { reset++ },
            savedStoreExists = { true }
        )

        repo.disablePersistentHistory(deleteSaved = false)
        repo.getRecentTranscriptions()

        assertFalse(repo.isOptInEnabled)
        assertEquals(0, reset)
        assertTrue(repo.hasSavedHistory())
        io.mockk.coVerify(exactly = 0) { dao.getAll() }
    }

    @Test
    fun `deleting the saved history leaves nothing visible`() = runTest {
        var available = false
        val repo = HistoryRepository(
            daoProvider = {
                if (available) DaoState.Open(io.mockk.mockk(relaxed = true))
                else DaoState.Unavailable(IllegalStateException("KeyStore occupato"))
            },
            isOptInEnabled = true
        )
        repo.saveTranscription("memoria.m4a", "Solo in memoria")
        available = true
        repo.saveTranscription("salvata.m4a", "Salvata")

        repo.disablePersistentHistory(deleteSaved = true)

        assertTrue(repo.getRecentTranscriptions().isEmpty())
    }

    @Test
    fun `deleting everything also deletes the transcriptions set aside`() = runTest {
        var isStoreSaved = true
        val repo = HistoryRepository(
            daoProvider = { throw AssertionError("The history is off: its database stays closed") },
            isOptInEnabled = false,
            resetStore = { isStoreSaved = false },
            savedStoreExists = { isStoreSaved },
        )
        repo.saveTranscription("audio.m4a", "Testo")

        repo.clearAllTranscriptions()

        assertFalse(repo.hasSavedHistory())
        assertTrue(repo.getRecentTranscriptions().isEmpty())
    }

    @Test
    fun `deleting everything with the history on keeps its database`() = runTest {
        var resets = 0
        val dao = io.mockk.mockk<TranscriptionDao>(relaxed = true)
        val repo = HistoryRepository(
            daoProvider = { DaoState.Open(dao) },
            isOptInEnabled = true,
            resetStore = { resets++ },
            savedStoreExists = { true },
        )

        repo.clearAllTranscriptions()

        io.mockk.coVerify(exactly = 1) { dao.clearAll() }
        assertEquals(0, resets)
    }

    @Test
    fun `transcriptions set aside do not stay visible in memory`() = runTest {
        val repo = HistoryRepository(
            daoProvider = { DaoState.Open(io.mockk.mockk(relaxed = true)) },
            isOptInEnabled = true
        )
        repo.saveTranscription("salvata.m4a", "Salvata")

        repo.disablePersistentHistory(deleteSaved = false)

        assertTrue(repo.getRecentTranscriptions().isEmpty())
    }

    @Test
    fun `turning history on saves the transcriptions kept in memory once, in their order`() = runTest {
        val inserted = mutableListOf<TranscriptionEntity>()
        val dao = io.mockk.mockk<TranscriptionDao>(relaxed = true)
        io.mockk.coEvery { dao.insert(capture(inserted)) } returns 1L
        val repo = HistoryRepository(daoProvider = { DaoState.Open(dao) }, isOptInEnabled = false)
        repo.saveTranscription("prima.m4a", "Prima")
        repo.saveTranscription("seconda.m4a", "Seconda")

        repo.saveSessionTranscriptions()
        assertTrue(inserted.isEmpty()) // still off: nothing is saved

        repo.isOptInEnabled = true
        repo.saveSessionTranscriptions()
        repo.saveSessionTranscriptions()

        assertEquals(listOf("prima.m4a", "seconda.m4a"), inserted.map { it.fileName })
        // Negative ids are only for the memory: the database gives its own.
        assertTrue(inserted.all { it.id == 0L })
        repo.isOptInEnabled = false
        assertTrue(repo.getRecentTranscriptions().isEmpty())
    }

    @Test
    fun `a transcription that cannot be saved stays in memory`() = runTest {
        val dao = io.mockk.mockk<TranscriptionDao>(relaxed = true)
        io.mockk.coEvery { dao.insert(any()) } throws IllegalStateException("Disco pieno")
        val repo = HistoryRepository(daoProvider = { DaoState.Open(dao) }, isOptInEnabled = false)
        repo.saveTranscription("audio.m4a", "Testo")

        repo.isOptInEnabled = true
        val result = runCatching { repo.saveSessionTranscriptions() }

        assertTrue(result.isFailure)
        repo.isOptInEnabled = false
        assertEquals(listOf("audio.m4a"), repo.getRecentTranscriptions().map { it.fileName })
    }

    @Test
    fun `a failed save is reported, stays visible and is saved at the next attempt`() = runTest {
        val saved = MutableStateFlow(listOf(TranscriptionEntity(1, "prima.m4a", "Prima")))
        var isDiskFull = true
        val dao = io.mockk.mockk<TranscriptionDao>()
        io.mockk.every { dao.getAllFlow() } returns saved
        io.mockk.coEvery { dao.insert(any()) } answers {
            if (isDiskFull) throw IllegalStateException("Disco pieno")
            saved.value = listOf(firstArg<TranscriptionEntity>().copy(id = 2)) + saved.value
            2L
        }
        val repo = HistoryRepository(daoProvider = { DaoState.Open(dao) }, isOptInEnabled = true)

        repo.saveTranscription("seconda.m4a", "Seconda")

        assertEquals(HistoryAvailability.UNAVAILABLE, repo.availability.value)
        assertEquals(listOf("Seconda", "Prima"), repo.getHistoryFlow().first().map { it.transcribedText })

        isDiskFull = false
        repo.saveSessionTranscriptions()

        assertEquals(HistoryAvailability.AVAILABLE, repo.availability.value)
        assertEquals(listOf(2L, 1L), repo.getHistoryFlow().first().map { it.id })
    }

    @Test
    fun `a database that cannot be read is reported, not shown as empty`() = runTest {
        val dao = io.mockk.mockk<TranscriptionDao>(relaxed = true)
        io.mockk.every { dao.getAllFlow() } returns flow { throw IllegalStateException("Database danneggiato") }
        val repo = HistoryRepository(daoProvider = { DaoState.Open(dao) }, isOptInEnabled = true)

        assertTrue(repo.getHistoryFlow().first().isEmpty())

        assertEquals(HistoryAvailability.UNAVAILABLE, repo.availability.value)
    }

    @Test
    fun `every thread gets the same repository`() {
        val instance = HistoryRepository::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val threads = Executors.newFixedThreadPool(8)
        try {
            repeat(50) {
                instance.set(null, null)
                val start = CyclicBarrier(8)
                val found = List(8) {
                    threads.submit(Callable {
                        start.await()
                        HistoryRepository.getInstance(RuntimeEnvironment.getApplication())
                    })
                }.map { it.get() }
                assertEquals(1, found.distinct().size)
            }
        } finally {
            threads.shutdown()
        }
    }
}
