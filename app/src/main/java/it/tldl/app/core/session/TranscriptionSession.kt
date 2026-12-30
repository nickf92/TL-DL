package it.tldl.app.core.session

import it.tldl.app.R
import it.tldl.app.core.service.ErrorReason
import it.tldl.app.core.service.MissingModelException
import it.tldl.app.core.audio.UnsupportedAudioException
import it.tldl.app.core.service.TranscriptionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Transcribes [audio], reporting each state through [onState]. */
typealias Transcriber = suspend (audio: File, onState: (TranscriptionState) -> Unit) -> Unit

/**
 * Every transcription of the process, one at a time and in the order they were submitted.
 *
 * Each request has its own id and state, so a screen shows only the request it started.
 * The session owns the copied audio of each request: a screen borrows it for playback and
 * [release]s it when closed for good; audio nobody releases expires after [audioMaxAgeMs].
 * Activity and foreground service are adapters of this class: neither keeps state of its own.
 */
class TranscriptionSession(
    private val scope: CoroutineScope,
    private val transcriber: Transcriber,
    private val clock: () -> Long = System::currentTimeMillis,
    private val audioMaxAgeMs: Long = AUDIO_MAX_AGE_MS,
) {

    private class Request(
        val id: Long,
        var submittedAt: Long,
        val source: String?,
        val import: Deferred<Result<File>>,
    ) {
        val state = MutableStateFlow<TranscriptionState>(TranscriptionState.Queued)
        var audio: File? = null
        var job: Job? = null
        var cancelled = false
        var seen = false
    }

    private val lock = Any()
    private val requests = LinkedHashMap<Long, Request>()
    private var nextId = 1L
    private val queue = Channel<Request>(Channel.UNLIMITED)

    private val _busy = MutableStateFlow(false)
    /** true while a request is waiting or running: the service stays in the foreground. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _current = MutableStateFlow<Long?>(null)
    /** The request being transcribed now, if any. */
    val current: StateFlow<Long?> = _current.asStateFlow()

    init {
        scope.launch { for (request in queue) run(request) }
    }

    /**
     * Queues a new transcription and returns its id at once. [import] copies the audio: it starts
     * right away, even while another request is running, because a shared content URI may stop
     * being readable once the sharing screen is gone.
     */
    fun submit(source: String? = null, import: suspend () -> File): Long {
        val request = synchronized(lock) {
            expireOldRequests()
            val id = nextId++
            val copy = scope.async(start = CoroutineStart.LAZY) {
                try {
                    Result.success(import())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
            Request(id, clock(), source, copy).also { requests[id] = it }
        }
        request.import.start()
        _busy.value = true
        queue.trySend(request)
        return request.id
    }

    /** The state of request [id], or null when this process does not know it (e.g. it was restarted). */
    fun observe(id: Long): StateFlow<TranscriptionState>? =
        synchronized(lock) { requests[id] }?.state?.asStateFlow()

    /** The result of request [id] is on screen: a notification would only repeat it. */
    fun markSeen(id: Long) {
        synchronized(lock) { requests[id]?.seen = true }
    }

    fun wasSeen(id: Long): Boolean = synchronized(lock) { requests[id]?.seen == true }

    /** The name of the app that shared the audio of request [id], when known. */
    fun sourceOf(id: Long): String? = synchronized(lock) { requests[id] }?.source

    /** The copied audio of request [id], once it is ready and until it is released. */
    fun audioOf(id: Long): File? =
        synchronized(lock) { requests[id] }?.audio?.takeIf { it.exists() }

    /**
     * Transcribes the audio of the failed request [id] again, under the same id. Returns false
     * when there is nothing to try again: it did not fail, or its audio is gone.
     */
    fun retry(id: Long): Boolean {
        val request = synchronized(lock) {
            val request = requests[id] ?: return false
            if (request.state.value !is TranscriptionState.Error || request.audio?.exists() != true) return false
            request.submittedAt = clock()
            request.seen = false
            request.state.value = TranscriptionState.Queued
            request
        }
        _busy.value = true
        queue.trySend(request)
        return true
    }

    /** Stops request [id]: it ends as [TranscriptionState.Cancelled] and no later state is shown. */
    fun cancel(id: Long) {
        val request = synchronized(lock) {
            val request = requests[id] ?: return
            if (request.state.value.isTerminal) return
            request.cancelled = true
            request.state.value = TranscriptionState.Cancelled
            request
        }
        request.import.cancel()
        request.job?.cancel()
        updateBusy()
    }

    /**
     * The screen of request [id] closed for good. A finished request's audio is deleted now;
     * a running one keeps it, so that the result reopened from the notification can play it,
     * until it expires.
     */
    fun release(id: Long) {
        synchronized(lock) {
            val request = requests[id] ?: return
            if (request.state.value.isTerminal) {
                request.audio?.delete()
                request.audio = null
            }
            expireOldRequests()
        }
    }

    private suspend fun run(request: Request) {
        val audio = try {
            request.import.await().getOrElse {
                setState(request, TranscriptionState.Error(R.string.error_audio_unreadable, ErrorReason.UNREADABLE_AUDIO))
                null
            }
        } catch (e: CancellationException) {
            null // cancelled while copying
        }
        if (audio == null) {
            updateBusy()
            return
        }

        val job = synchronized(lock) {
            if (request.cancelled) {
                audio.delete() // its screen may be gone already: nobody would release it
                null
            } else scope.launch(start = CoroutineStart.LAZY) { transcribe(request, audio) }.also {
                request.audio = audio
                request.job = it
            }
        }
        if (job != null) {
            _current.value = request.id
            job.start()
            job.join()
            _current.value = null
        }
        if (!request.state.value.isTerminal) {
            setState(request, TranscriptionState.Error(R.string.error_transcription))
        }
        updateBusy()
    }

    private suspend fun transcribe(request: Request, audio: File) {
        try {
            transcriber(audio) { state -> setState(request, state) }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // Also a native library that fails to load: the request ends, the session goes on.
            setState(request, when (t) {
                is MissingModelException -> TranscriptionState.Error(R.string.error_no_model, ErrorReason.NO_MODEL)
                is UnsupportedAudioException -> TranscriptionState.Error(R.string.error_audio_unsupported, ErrorReason.UNREADABLE_AUDIO)
                else -> TranscriptionState.Error(R.string.error_transcription)
            })
        }
    }

    /** Ignores every state after a cancel or a terminal state. */
    private fun setState(request: Request, state: TranscriptionState) {
        synchronized(lock) {
            if (request.cancelled || request.state.value.isTerminal) return
            request.state.value = state
        }
    }

    private fun updateBusy() {
        _busy.value = synchronized(lock) { requests.values.any { !it.state.value.isTerminal } }
    }

    /** Forgets the finished requests older than [audioMaxAgeMs] and deletes their audio. Holds [lock]. */
    private fun expireOldRequests() {
        val now = clock()
        val iterator = requests.values.iterator()
        while (iterator.hasNext()) {
            val request = iterator.next()
            if (request.state.value.isTerminal && now - request.submittedAt > audioMaxAgeMs) {
                request.audio?.delete()
                iterator.remove()
            }
        }
    }

    companion object {
        /** How long the audio of a request stays available for playback when nobody releases it. */
        const val AUDIO_MAX_AGE_MS = 60 * 60 * 1000L
    }
}
