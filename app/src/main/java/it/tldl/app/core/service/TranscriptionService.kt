package it.tldl.app.core.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.os.bundleOf
import it.tldl.app.R
import it.tldl.app.core.session.TranscriptionSession
import it.tldl.app.core.session.TranscriptionSessions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The foreground service type of the transcription on [sdkInt]: media processing where it exists
 * (Android 15+), otherwise data sync, the only declared type that older versions accept.
 */
internal fun transcriptionServiceType(sdkInt: Int = Build.VERSION.SDK_INT): Int =
    if (sdkInt >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
    } else {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
    }

/**
 * Adapter of the [TranscriptionSession] for Android: keeps the process in the foreground while
 * the session has work, shows its progress in a notification, and stops as soon as the queue
 * is empty. It holds no transcription state of its own.
 */
class TranscriptionService : Service() {

    // Main thread: the end of the work and a new ACTION_START never interleave.
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var session: TranscriptionSession
    private var watchJob: Job? = null
    /** The request the notification is about: the running one, then the last one that ran. */
    private var notifiedRequestId: Long? = null

    companion object {
        const val CHANNEL_ID = "tldl_transcription_channel"
        const val NOTIFICATION_ID = 1001
        /** The session has new work: stay in the foreground until it is done. */
        const val ACTION_START = "ACTION_START"
        /** Cancels the request in [EXTRA_REQUEST_ID]. */
        const val ACTION_CANCEL = "ACTION_CANCEL"
        /** Id of a [TranscriptionSession] request, also passed to the result screen. */
        const val EXTRA_REQUEST_ID = "EXTRA_REQUEST_ID"

        /** Removes the result notification of request [id], now read; another request's one stays. */
        fun dismissResult(context: Context, id: Long) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val shown = manager.activeNotifications.firstOrNull { it.id == NOTIFICATION_ID }?.notification ?: return
            if (shown.extras.getLong(EXTRA_REQUEST_ID, -1L) == id) manager.cancel(NOTIFICATION_ID)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        session = TranscriptionSessions.get(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // Every startForegroundService needs its startForeground, even if work is already running.
                val waiting = NotificationContent(
                    getString(R.string.transcription_in_progress_title), getString(R.string.sheet_waiting)
                )
                enterForeground(buildNotification(waiting, 0))
                if (watchJob?.isActive != true) watchJob = serviceScope.launch { watchSession() }
            }
            ACTION_CANCEL -> {
                val id = intent.getLongExtra(EXTRA_REQUEST_ID, -1L)
                if (id >= 0) session.cancel(id)
                if (watchJob?.isActive != true) stopSelf()
            }
            else -> if (watchJob?.isActive != true) stopSelf()
        }
        return START_NOT_STICKY
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun watchSession() {
        val progress = serviceScope.launch {
            session.current.filterNotNull()
                .flatMapLatest { id ->
                    notifiedRequestId = id
                    session.observe(id)?.map { id to it } ?: emptyFlow()
                }
                .collect { (_, state) -> showProgress(state) }
        }
        // A request submitted while the previous one ends keeps the session busy: check again.
        while (true) {
            session.busy.first { !it }
            if (!session.busy.value) break
        }
        progress.cancel()
        finishForeground()
    }

    private fun showProgress(state: TranscriptionState) {
        val content = progressContent(resources, state) ?: return
        updateNotification(content, (state as? TranscriptionState.Transcribing)?.progress ?: 0)
    }

    /** No work left: the notification shows the last result, without keeping the service alive. */
    private fun finishForeground() {
        val id = notifiedRequestId
        // Already read in the sheet: nothing to notify.
        val result = id?.takeUnless { session.wasSeen(it) }?.let {
            resultContent(resources, session.observe(it)?.value, session.sourceOf(it), NotificationText.isShown(this))
        }
        if (result != null) {
            updateNotification(result, 100, isFinished = true)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        } else {
            // Seen, cancelled, or nothing ran: no result to open.
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun enterForeground(notification: Notification) {
        // Not ServiceCompat: androidx.core 1.13 drops the types it does not know, such as
        // mediaProcessing, and Android 14+ refuses a foreground service with no type.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, transcriptionServiceType())
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /** Android 15+ stops a foreground service after 6 hours: end the running request cleanly first. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        session.current.value?.let { session.cancel(it) }
        updateNotification(
            NotificationContent(getString(R.string.sheet_failed_title), getString(R.string.transcription_timed_out)), 0, isFinished = true
        )
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    private fun updateNotification(content: NotificationContent, progress: Int, isFinished: Boolean = false) {
        try {
            val notification = buildNotification(content, progress, isFinished)
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, notification)
        } catch (t: Throwable) {
            // Ignore notification error if service unattached in tests
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.channel_transcription),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.channel_transcription_description)
                }
                val manager = getSystemService(NotificationManager::class.java)
                manager?.createNotificationChannel(channel)
            } catch (t: Throwable) {
                // Ignore channel creation error if unattached in tests
            }
        }
    }

    private fun buildNotification(content: NotificationContent, progress: Int, isFinished: Boolean = false): Notification {
        val openIntent = Intent(this, it.tldl.app.TransparentShareActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            notifiedRequestId?.let { putExtra(EXTRA_REQUEST_ID, it) }
        }
        val pendingIntent = android.app.PendingIntent.getActivity(
            this,
            0,
            openIntent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(content.title)
            .setContentText(content.text)
            .setSmallIcon(it.tldl.app.R.drawable.ic_stat_tldl)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOnlyAlertOnce(true)
            // The transcription may be private: not on a watch or another connected device.
            .setLocalOnly(true)
            .setContentIntent(pendingIntent)
            .setOngoing(!isFinished)
            .setAutoCancel(isFinished)
            .addExtras(bundleOf(EXTRA_REQUEST_ID to (notifiedRequestId ?: -1L)))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (!isFinished) {
            val cancelIntent = Intent(this, TranscriptionService::class.java).apply {
                action = ACTION_CANCEL
                notifiedRequestId?.let { putExtra(EXTRA_REQUEST_ID, it) }
            }
            val cancelPendingIntent = android.app.PendingIntent.getService(
                this,
                1,
                cancelIntent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            val isIndeterminate = progress <= 0
            builder.setProgress(100, progress, isIndeterminate)
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.action_cancel),
                cancelPendingIntent
            )
        } else {
            val failedTitle = getString(R.string.sheet_failed_title)
            builder.setProgress(0, 0, false)
            if (content.expandable) {
                builder.setStyle(NotificationCompat.BigTextStyle().bigText(content.text))
            }
            // The transcription may be private: on the lock screen only that it is done.
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            builder.setPublicVersion(
                NotificationCompat.Builder(this, CHANNEL_ID)
                    .setSmallIcon(it.tldl.app.R.drawable.ic_stat_tldl)
                    .setContentTitle(if (content.title == failedTitle) failedTitle else getString(R.string.transcription_done_title))
                    .build()
            )
            builder.addAction(
                android.R.drawable.ic_menu_view,
                getString(R.string.action_open),
                pendingIntent
            )
        }

        return builder.build()
    }

}
