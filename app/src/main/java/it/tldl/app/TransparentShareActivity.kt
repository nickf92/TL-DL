package it.tldl.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import it.tldl.app.core.audio.AudioCleanupWorker
import it.tldl.app.core.audio.PlaybackInterruptions
import it.tldl.app.core.audio.SharedAudioImporter
import it.tldl.app.core.service.ErrorReason
import it.tldl.app.core.service.TranscriptionService
import it.tldl.app.core.service.TranscriptionState
import it.tldl.app.core.session.TranscriptionSession
import it.tldl.app.core.session.TranscriptionSessions
import it.tldl.app.core.stt.ModelManager
import it.tldl.app.ui.copyText
import it.tldl.app.ui.SheetBatch
import it.tldl.app.ui.SheetPlayback
import it.tldl.app.ui.TranscriptionBottomSheet
import it.tldl.app.ui.batchLabel
import it.tldl.app.ui.batchSummary
import it.tldl.app.ui.sheetTitle
import it.tldl.app.ui.sheetUiState
import it.tldl.app.ui.unfinished
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

class TransparentShareActivity : ComponentActivity() {

    companion object {
        private const val KEY_REQUEST_IDS = "request_ids"
        private const val KEY_SELECTED = "selected"
    }

    private lateinit var session: TranscriptionSession
    /** The transcriptions this sheet owns, one per shared voice message, in queue order. */
    private var requestIds: List<Long> = emptyList()
    /** Which of [requestIds] the sheet shows. */
    private var selected by mutableIntStateOf(0)
    /** The transcription shown: the only one whose audio the player reads. */
    private val requestId: Long? get() = requestIds.getOrNull(selected)
    private var activeMediaPlayer: android.media.MediaPlayer? = null
    private var isAudioPlaying by mutableStateOf(false)
    private val interruptions by lazy { PlaybackInterruptions(this) { pausePlayback() } }
    private var canAskNotifications by mutableStateOf(false)

    private val notificationsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (!isGranted) showMessage(R.string.notifications_denied)
    }
    private val snackbarHostState = SnackbarHostState()

    /** Shows a message at the bottom of the sheet, in place of the one there now. */
    private fun showMessage(@StringRes text: Int) {
        snackbarHostState.currentSnackbarData?.dismiss()
        lifecycleScope.launch { snackbarHostState.showSnackbar(getString(text)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val audioUris = sharedAudioUris(intent)

        canAskNotifications = NotificationPermission.shouldAsk(this)
        session = TranscriptionSessions.get(this)
        // After a rotation, or reopened from the notification: the same transcriptions.
        val restored = savedInstanceState?.getLongArray(KEY_REQUEST_IDS)?.toList()
            ?: listOfNotNull(intent?.getLongExtra(TranscriptionService.EXTRA_REQUEST_ID, -1L)?.takeIf { it >= 0 })
        // The process was restarted: the transcriptions it ran are gone.
        requestIds = restored.filter { session.observe(it) != null }
        val lost = restored.isNotEmpty() && requestIds.isEmpty()

        if (savedInstanceState == null && restored.isEmpty() && audioUris.isNotEmpty()) {
            // Submitted in order: the session transcribes them one after the other.
            val source = sharingAppName()
            requestIds = audioUris.map { submit(it, source) }
            startTranscriptionService()
            AudioCleanupWorker.schedule(this)
            ShareShortcuts.reportUsed(this)
        }
        selected = (savedInstanceState?.getInt(KEY_SELECTED) ?: 0).coerceIn(0, (requestIds.size - 1).coerceAtLeast(0))

        val noRequest: StateFlow<TranscriptionState> = MutableStateFlow(
            TranscriptionState.Error(
                if (lost) R.string.sheet_expired else R.string.sheet_no_audio,
                ErrorReason.UNREADABLE_AUDIO
            )
        )

        // With the sheet on screen the results need no notification; one shown meanwhile goes away.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                transcribeIfModelReady()
                requestIds.forEach { id ->
                    launch {
                        // Every result, also the one after a retry.
                        session.observe(id)?.filter { it.isTerminal }?.collect {
                            session.markSeen(id)
                            TranscriptionService.dismissResult(this@TransparentShareActivity, id)
                        }
                    }
                }
            }
        }

        setContent {
            it.tldl.app.ui.theme.AppTheme {
                val shownId = requestId
                val state by remember(shownId) { shownId?.let { session.observe(it) } ?: noRequest }.collectAsState()
                // Every voice message of the share, for the summary line.
                val batchStates = requestIds.map { id -> (session.observe(id) ?: noRequest).collectAsState().value }
                var playbackPositionMs by remember { mutableLongStateOf(0L) }
                var playbackDurationMs by remember { mutableLongStateOf(0L) }

                // Another voice message shown: its own audio, from the start.
                LaunchedEffect(shownId) {
                    releasePlayer()
                    playbackPositionMs = 0L
                    playbackDurationMs = 0L
                }

                // Follows the player while it plays; once paused or finished, keeps the last position.
                LaunchedEffect(isAudioPlaying) {
                    do {
                        activeMediaPlayer?.let { player ->
                            val duration = player.duration.toLong()
                            val position = player.currentPosition.toLong()
                            playbackDurationMs = duration
                            // At the end the player rewinds: don't leave a full bar behind.
                            playbackPositionMs = if (!isAudioPlaying && position >= duration - 200) 0L else position
                        }
                        if (isAudioPlaying) delay(200)
                    } while (isAudioPlaying)
                }

                // Read again at every state change: the audio is ready once copied.
                val isAudioAvailable = requestId?.let { id -> session.audioOf(id) } != null

                // Open the audio as soon as it is there: the slider shows its length before Play.
                LaunchedEffect(isAudioAvailable, shownId) {
                    if (isAudioAvailable) {
                        preparedPlayer()?.let { player ->
                            playbackDurationMs = player.duration.toLong()
                        }
                    }
                }

                TranscriptionBottomSheet(
                    title = sheetTitle(resources, requestId?.let { id -> session.sourceOf(id) }),
                    uiState = sheetUiState(state),
                    snackbarHostState = snackbarHostState,
                    playback = SheetPlayback(
                        isAvailable = isAudioAvailable,
                        isPlaying = isAudioPlaying,
                        positionMs = playbackPositionMs,
                        durationMs = playbackDurationMs,
                    ),
                    onCopyClick = { textToCopy ->
                        copyToClipboard(textToCopy)
                    },
                    onShareClick = { textToShare ->
                        shareText(textToShare)
                    },
                    onPlayAudioClick = { toggleAudioPlayback() },
                    onSeekAudio = { positionMs ->
                        activeMediaPlayer?.let { player ->
                            try {
                                player.seekTo(positionMs.toInt())
                                playbackPositionMs = positionMs
                            } catch (e: IllegalStateException) {
                                android.util.Log.e("TransparentShareActivity", "Cannot seek the audio", e)
                            }
                        }
                    },
                    onDismiss = {
                        finish()
                    },
                    onChooseModel = {
                        val intent = Intent(this@TransparentShareActivity, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
                        // The sheet stays underneath, with its audio: see transcribeIfModelReady.
                        startActivity(intent)
                    },
                    onOpenApp = {
                        val intent = Intent(this@TransparentShareActivity, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                        startActivity(intent)
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            overrideActivityTransition(
                                OVERRIDE_TRANSITION_OPEN,
                                R.anim.slide_in_up,
                                R.anim.slide_out_top
                            )
                        } else {
                            @Suppress("DEPRECATION")
                            overridePendingTransition(R.anim.slide_in_up, R.anim.slide_out_top)
                        }
                        finish()
                    },
                    onRetryClick = {
                        if (requestId?.let { session.retry(it) } == true) startTranscriptionService()
                    },
                    onEnableNotifications = if (canAskNotifications) ({
                        NotificationPermission.markAsked(this)
                        canAskNotifications = false
                        notificationsLauncher.launch(NotificationPermission.NAME)
                    }) else null,
                    onCancelClick = {
                        requestId?.let { session.cancel(it) }
                        // With other voice messages still running, stay to show them.
                        if (unfinished(requestIds, ::stateOf).isEmpty()) finish()
                    },
                    batch = batchLabel(resources, selected, requestIds.size)?.let { label ->
                        SheetBatch(
                            label = label,
                            summary = batchSummary(resources, batchStates),
                            onPreviousClick = if (selected > 0) ({ selected -= 1 }) else null,
                            onNextClick = if (selected < requestIds.size - 1) ({ selected += 1 }) else null,
                            onCancelAllClick = {
                                unfinished(requestIds, ::stateOf).forEach { session.cancel(it) }
                                finish()
                            }
                        )
                    }
                )
            }
        }
    }

    /**
     * The player for this request's audio, prepared but not started, so the
     * slider knows the length and can seek before the first Play. Null while
     * the audio is not there yet or cannot be opened.
     */
    private fun preparedPlayer(): android.media.MediaPlayer? {
        activeMediaPlayer?.let { return it }
        val file = requestId?.let { session.audioOf(it) } ?: return null
        return try {
            android.media.MediaPlayer().apply {
                setAudioAttributes(PlaybackInterruptions.AUDIO_ATTRIBUTES)
                setDataSource(file.absolutePath)
                prepare()
                setOnCompletionListener { finished ->
                    // Back to the start: Play restarts the audio.
                    finished.seekTo(0)
                    isAudioPlaying = false
                    interruptions.stop()
                }
            }.also { activeMediaPlayer = it }
        } catch (e: Exception) {
            android.util.Log.e("TransparentShareActivity", "Cannot open the audio file", e)
            null
        }
    }

    private fun toggleAudioPlayback() {
        val player = preparedPlayer()
        if (player == null) {
            showMessage(R.string.player_error)
            return
        }

        try {
            if (player.isPlaying) {
                pausePlayback()
            } else if (!interruptions.start()) {
                showMessage(R.string.player_error)
            } else {
                if (player.currentPosition >= player.duration - 100) {
                    player.seekTo(0)
                }
                player.start()
                isAudioPlaying = true
            }
        } catch (e: Exception) {
            android.util.Log.e("TransparentShareActivity", "Error playing audio file", e)
            showMessage(R.string.player_error)
            isAudioPlaying = false
            interruptions.stop()
        }
    }

    private fun pausePlayback() {
        if (!isAudioPlaying) return
        try {
            activeMediaPlayer?.pause()
        } catch (e: IllegalStateException) {
            android.util.Log.e("TransparentShareActivity", "Cannot pause the audio", e)
        }
        isAudioPlaying = false
        interruptions.stop()
    }

    /** The sheet is no longer on screen: a voice message must not go on where nobody can stop it. */
    override fun onStop() {
        super.onStop()
        pausePlayback()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLongArray(KEY_REQUEST_IDS, requestIds.toLongArray())
        outState.putInt(KEY_SELECTED, selected)
    }

    override fun onDestroy() {
        super.onDestroy()
        releasePlayer()

        // Closed for good (not a rotation): the session may delete the audio.
        if (isFinishing) requestIds.forEach { session.release(it) }
    }

    private fun releasePlayer() {
        try {
            activeMediaPlayer?.stop()
            activeMediaPlayer?.release()
        } catch (e: Exception) {}
        activeMediaPlayer = null
        isAudioPlaying = false
        interruptions.stop()
    }

    /** Back from the settings with a model: the voice messages that needed one start by themselves. */
    private fun transcribeIfModelReady() {
        val waiting = requestIds.filter { (stateOf(it) as? TranscriptionState.Error)?.reason == ErrorReason.NO_MODEL }
        if (waiting.isEmpty() || ModelManager(this).getActiveModel() == null) return
        if (waiting.count { session.retry(it) } > 0) startTranscriptionService()
    }

    private fun stateOf(id: Long): TranscriptionState = session.observe(id)?.value ?: TranscriptionState.Cancelled

    /** Every audio file of a share, one or several, in the order they were shared. */
    private fun sharedAudioUris(intent: Intent?): List<Uri> = when (intent?.action) {
        Intent.ACTION_SEND -> listOfNotNull(
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            }
        )
        Intent.ACTION_SEND_MULTIPLE -> (
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
            }
        ).orEmpty().filterNotNull().distinct()
        else -> emptyList()
    }

    /** The app that shared the audio, when Android tells it, for the notification title. */
    private fun sharingAppName(): String? {
        val packageName = referrer?.takeIf { it.scheme == "android-app" }?.host
        return it.tldl.app.core.service.sourceAppLabel(packageName) { name ->
            try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(name, 0)).toString()
            } catch (e: Exception) {
                null // not visible to this app
            }
        }
    }

    /** Queues the shared audio in the session. */
    private fun submit(uri: Uri, source: String?): Long {
        val appContext = applicationContext
        val resolver = contentResolver
        return session.submit(source = source) {
            val target = SharedAudioImporter.cacheFileFor(appContext.cacheDir, resolver.getType(uri))
            SharedAudioImporter.import(resolver, uri, target)
        }
    }

    /** Keeps the process in the foreground for the session's work. */
    private fun startTranscriptionService() {
        val intent = Intent(applicationContext, TranscriptionService::class.java).apply {
            action = TranscriptionService.ACTION_START
        }
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                applicationContext.startForegroundService(intent)
            } else {
                applicationContext.startService(intent)
            }
        } catch (e: Exception) {
            // The transcription still runs, only without the foreground notification.
            android.util.Log.e("TransparentShareActivity", "Cannot start the foreground service", e)
        }
    }

    private fun copyToClipboard(text: String) {
        // The sheet confirms the copy where Android does not (see systemConfirmsCopy).
        copyText(this, getString(R.string.clip_label_transcription), text)
    }

    private fun shareText(text: String) {
        val sendIntent = Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, text)
            type = "text/plain"
        }
        startActivity(Intent.createChooser(sendIntent, getString(R.string.share_transcription)))
    }
}
