package it.tldl.app.core.audio

import android.content.Context
import androidx.work.ListenableWorker.Result
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import it.tldl.app.core.session.TranscriptionSession
import it.tldl.app.core.session.TranscriptionSessions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class AudioCleanupWorkerTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(Job() + Dispatchers.IO)
    private val session = TranscriptionSession(scope, transcriber = { _, _ -> })

    @Before
    fun setUp() = TranscriptionSessions.set(session)

    @After
    fun tearDown() {
        TranscriptionSessions.set(null)
        scope.cancel()
    }

    private fun copy(name: String, ageMs: Long) = File(context.cacheDir, "input_audio_$name.ogg").apply {
        writeText("x")
        setLastModified(System.currentTimeMillis() - ageMs)
    }

    private fun run(): Result = runBlocking { TestListenableWorkerBuilder<AudioCleanupWorker>(context).build().doWork() }

    @Test
    fun `an old copy is deleted`() {
        val old = copy("old", SharedAudioImporter.ORPHAN_MAX_AGE_MS + 60_000)

        assertEquals(Result.success(), run())
        assertFalse(old.exists())
    }

    @Test
    fun `a recent copy stays and is checked again later`() {
        val recent = copy("recent", 60_000)

        assertEquals(Result.retry(), run())
        assertTrue(recent.exists())
    }

    @Test
    fun `nothing is deleted while a transcription is waiting`() {
        val queued = copy("queued", SharedAudioImporter.ORPHAN_MAX_AGE_MS + 60_000)
        val gate = CompletableDeferred<File>()
        session.submit { gate.await() }

        assertEquals(Result.retry(), run())
        assertTrue(queued.exists())
    }

    @Test
    fun `a new share replaces the cleanup already planned`() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)

        AudioCleanupWorker.schedule(context)
        AudioCleanupWorker.schedule(context)

        val planned = WorkManager.getInstance(context).getWorkInfosForUniqueWork(AudioCleanupWorker.WORK_NAME).get()
        assertEquals(listOf(WorkInfo.State.ENQUEUED), planned.map { it.state })
        assertEquals(SharedAudioImporter.ORPHAN_MAX_AGE_MS, planned.single().initialDelayMillis)
    }
}
