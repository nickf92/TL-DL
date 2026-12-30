package it.tldl.app.core.audio

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.tldl.app.core.session.TranscriptionSessions
import java.util.concurrent.TimeUnit

/**
 * Deletes the shared audio left in the cache once it is too old, even if the app is not opened
 * again: a timer of the process would stop with it.
 */
class AudioCleanupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // The audio of a long queue may be old and still waiting for its turn.
        if (TranscriptionSessions.get(applicationContext).busy.value) return Result.retry()
        SharedAudioImporter.deleteOrphans(applicationContext.cacheDir)
        // Some may be a little too recent: come back for them.
        return if (SharedAudioImporter.copies(applicationContext.cacheDir).isEmpty()) Result.success() else Result.retry()
    }

    companion object {
        const val WORK_NAME = "delete_shared_audio"

        /** To call at every share: the wait starts again from the last one. */
        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<AudioCleanupWorker>()
                .setInitialDelay(SharedAudioImporter.ORPHAN_MAX_AGE_MS, TimeUnit.MILLISECONDS)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
