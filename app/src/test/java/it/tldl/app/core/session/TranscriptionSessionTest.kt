package it.tldl.app.core.session

import it.tldl.app.R
import it.tldl.app.core.service.ErrorReason
import it.tldl.app.core.service.MissingModelException
import it.tldl.app.core.audio.UnsupportedAudioException
import it.tldl.app.core.service.TranscriptionState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class TranscriptionSessionTest {

    /** Transcribes each audio as "text of <name>", waiting for [gate] when one is set. */
    private class FakeTranscriber {
        val started = mutableListOf<String>()
        var running = 0
        var maxRunning = 0
        val gates = mutableMapOf<String, CompletableDeferred<Unit>>()

        val transcriber: Transcriber = { audio, onState ->
            started += audio.name
            running++
            maxRunning = maxOf(maxRunning, running)
            try {
                onState(TranscriptionState.Decoding)
                onState(TranscriptionState.Transcribing(50, "parziale ${audio.name}"))
                gates[audio.name]?.await()
                onState(TranscriptionState.Success("testo di ${audio.name}"))
            } finally {
                running--
            }
        }
    }

    private fun audio(name: String): File =
        File.createTempFile("audio_$name", ".ogg").apply { writeText("audio") }

    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun cancelScopes() = scopes.forEach { it.cancel() }

    /**
     * A scope on the test scheduler, not backgroundScope: advanceUntilIdle does not run
     * background work, and the session's worker runs there.
     */
    private fun TestScope.sessionScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)).also { scopes += it }

    private fun TestScope.session(fake: FakeTranscriber, now: () -> Long = { 0L }) =
        TranscriptionSession(sessionScope(), fake.transcriber, clock = now)

    @Test
    fun `a request ends with its own result and its audio`() = runTest {
        val fake = FakeTranscriber()
        val session = session(fake)
        val file = audio("a")

        val id = session.submit { file }
        advanceUntilIdle()

        assertEquals(TranscriptionState.Success("testo di ${file.name}"), session.observe(id)!!.value)
        assertEquals(file, session.audioOf(id))
        assertFalse(session.busy.value)
    }

    @Test
    fun `a new request never shows the text of the previous one`() = runTest {
        val session = session(FakeTranscriber())
        val first = session.submit { audio("a") }
        advanceUntilIdle()

        val second = session.submit { audio("b") }

        assertTrue(session.observe(first)!!.value is TranscriptionState.Success)
        assertEquals(TranscriptionState.Queued, session.observe(second)!!.value)
    }

    @Test
    fun `requests run one at a time in the order they were submitted`() = runTest {
        val fake = FakeTranscriber()
        val session = session(fake)
        val a = audio("a")
        val b = audio("b")
        fake.gates[a.name] = CompletableDeferred()

        val first = session.submit { a }
        val second = session.submit { b }
        runCurrent()

        assertEquals(listOf(a.name), fake.started)
        assertEquals(TranscriptionState.Queued, session.observe(second)!!.value)
        assertTrue(session.busy.value)

        fake.gates[a.name]!!.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(a.name, b.name), fake.started)
        assertEquals(1, fake.maxRunning)
        assertTrue(session.observe(first)!!.value is TranscriptionState.Success)
        assertTrue(session.observe(second)!!.value is TranscriptionState.Success)
        assertFalse(session.busy.value)
    }

    @Test
    fun `cancel stops the running request and the queue goes on`() = runTest {
        val fake = FakeTranscriber()
        val session = session(fake)
        val a = audio("a")
        val b = audio("b")
        fake.gates[a.name] = CompletableDeferred()
        val first = session.submit { a }
        val second = session.submit { b }
        runCurrent()

        session.cancel(first)
        advanceUntilIdle()

        assertEquals(TranscriptionState.Cancelled, session.observe(first)!!.value)
        assertTrue(session.observe(second)!!.value is TranscriptionState.Success)
    }

    @Test
    fun `no result is shown after a cancel, even if the work still ends`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val session = TranscriptionSession(sessionScope(), transcriber = { _, onState ->
            withContext(NonCancellable) {
                gate.await()
                onState(TranscriptionState.Success("troppo tardi"))
            }
        })
        val id = session.submit { audio("a") }
        runCurrent()

        session.cancel(id)
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(TranscriptionState.Cancelled, session.observe(id)!!.value)
    }

    @Test
    fun `a request cancelled while queued never runs`() = runTest {
        val fake = FakeTranscriber()
        val session = session(fake)
        val a = audio("a")
        val b = audio("b")
        fake.gates[a.name] = CompletableDeferred()
        session.submit { a }
        val second = session.submit { b }
        runCurrent()

        session.cancel(second)
        fake.gates[a.name]!!.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(a.name), fake.started)
        assertEquals(TranscriptionState.Cancelled, session.observe(second)!!.value)
        assertFalse(session.busy.value)
    }

    @Test
    fun `the audio of a request cancelled and closed while queued is deleted`() = runTest {
        val fake = FakeTranscriber()
        val session = session(fake)
        val a = audio("a")
        val b = audio("b")
        fake.gates[a.name] = CompletableDeferred()
        session.submit { a }
        val second = session.submit { b }
        runCurrent()

        session.cancel(second)
        session.release(second)
        fake.gates[a.name]!!.complete(Unit)
        advanceUntilIdle()

        assertFalse(b.exists())
        assertTrue(a.exists())
    }

    @Test
    fun `an unreadable audio ends in an error and the next request still runs`() = runTest {
        val session = session(FakeTranscriber())

        val broken = session.submit { throw IOException("permesso revocato") }
        val next = session.submit { audio("b") }
        advanceUntilIdle()

        assertEquals(TranscriptionState.Error(R.string.error_audio_unreadable, ErrorReason.UNREADABLE_AUDIO), session.observe(broken)!!.value)
        assertNull(session.audioOf(broken))
        assertTrue(session.observe(next)!!.value is TranscriptionState.Success)
    }

    @Test
    fun `a failing transcription ends in an error without technical details`() = runTest {
        val session = TranscriptionSession(sessionScope(), transcriber = { _, _ ->
            throw IllegalStateException("onnxruntime: bad alloc")
        })

        val id = session.submit { audio("a") }
        advanceUntilIdle()

        assertEquals(TranscriptionState.Error(R.string.error_transcription), session.observe(id)!!.value)
        assertFalse(session.busy.value)
    }

    @Test
    fun `a missing model ends in an error the sheet can recognise`() = runTest {
        val session = TranscriptionSession(sessionScope(), transcriber = { _, _ ->
            throw MissingModelException("Nessun modello scaricato")
        })

        val id = session.submit { audio("a") }
        advanceUntilIdle()

        assertEquals(
            TranscriptionState.Error(R.string.error_no_model, ErrorReason.NO_MODEL),
            session.observe(id)!!.value
        )
    }

    @Test
    fun `release deletes the audio of a finished request`() = runTest {
        val session = session(FakeTranscriber())
        val file = audio("a")
        val id = session.submit { file }
        advanceUntilIdle()

        session.release(id)

        assertFalse(file.exists())
        assertNull(session.audioOf(id))
        assertNotNull(session.observe(id))
    }

    @Test
    fun `release during the transcription keeps the audio for the result`() = runTest {
        val fake = FakeTranscriber()
        val session = session(fake)
        val file = audio("a")
        fake.gates[file.name] = CompletableDeferred()
        val id = session.submit { file }
        runCurrent()

        session.release(id)
        fake.gates[file.name]!!.complete(Unit)
        advanceUntilIdle()

        assertEquals(file, session.audioOf(id))
    }

    @Test
    fun `finished requests expire with their audio`() = runTest {
        var now = 0L
        val session = session(FakeTranscriber()) { now }
        val file = audio("a")
        val old = session.submit { file }
        advanceUntilIdle()

        now = TranscriptionSession.AUDIO_MAX_AGE_MS + 1
        session.submit { audio("b") }

        assertNull(session.observe(old))
        assertFalse(file.exists())
    }

    @Test
    fun `an unknown request has no state`() = runTest {
        val session = session(FakeTranscriber())

        assertNull(session.observe(42))
        assertNull(session.audioOf(42))
    }

    @Test
    fun `a request remembers the app that shared its audio`() = runTest {
        val session = session(FakeTranscriber())

        val id = session.submit(source = "WhatsApp") { audio("a") }
        val other = session.submit { audio("b") }

        assertEquals("WhatsApp", session.sourceOf(id))
        assertNull(session.sourceOf(other))
    }

    @Test
    fun `only the request on screen counts as seen`() = runTest {
        val session = session(FakeTranscriber())
        val shown = session.submit { audio("a") }
        val other = session.submit { audio("b") }

        session.markSeen(shown)

        assertTrue(session.wasSeen(shown))
        assertFalse(session.wasSeen(other))
        assertFalse(session.wasSeen(42))
    }

    @Test
    fun `an unsupported audio says so and is not worth a retry`() = runTest {
        val session = TranscriptionSession(sessionScope(), transcriber = { _, _ ->
            throw UnsupportedAudioException("Formato audio non supportato", IOException("contenitore"))
        })

        val id = session.submit { audio("a") }
        advanceUntilIdle()

        assertEquals(
            TranscriptionState.Error(R.string.error_audio_unsupported, ErrorReason.UNREADABLE_AUDIO),
            session.observe(id)!!.value
        )
    }

    @Test
    fun `a retry transcribes the same audio under the same id`() = runTest {
        var attempts = 0
        val session = TranscriptionSession(sessionScope(), transcriber = { _, onState ->
            if (++attempts == 1) throw IllegalStateException("memoria finita")
            onState(TranscriptionState.Success("seconda volta"))
        })
        val id = session.submit { audio("a") }
        advanceUntilIdle()
        session.markSeen(id)

        assertTrue(session.retry(id))
        assertEquals(TranscriptionState.Queued, session.observe(id)!!.value)
        assertTrue(session.busy.value)
        assertFalse(session.wasSeen(id))
        advanceUntilIdle()

        assertEquals(TranscriptionState.Success("seconda volta"), session.observe(id)!!.value)
        assertFalse(session.busy.value)
    }

    @Test
    fun `only a failed request whose audio is still there can be tried again`() = runTest {
        val done = session(FakeTranscriber())
        val finished = done.submit { audio("a") }
        val unreadable = done.submit { throw IOException("permesso revocato") }
        advanceUntilIdle()

        assertFalse(done.retry(finished))
        assertFalse(done.retry(unreadable))
        assertFalse(done.retry(42))
    }

    @Test
    fun `a request without a model can start again once there is one`() = runTest {
        var hasModel = false
        val session = TranscriptionSession(sessionScope(), transcriber = { _, onState ->
            if (!hasModel) throw MissingModelException("Nessun modello scaricato")
            onState(TranscriptionState.Success("fatto"))
        })
        val id = session.submit { audio("a") }
        advanceUntilIdle()

        hasModel = true
        assertTrue(session.retry(id))
        advanceUntilIdle()

        assertEquals(TranscriptionState.Success("fatto"), session.observe(id)!!.value)
    }
}
