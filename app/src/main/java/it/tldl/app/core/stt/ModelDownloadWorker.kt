package it.tldl.app.core.stt

import it.tldl.app.R
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Downloads every file of one model. An interrupted download goes on from where it stopped. */
class ModelDownloadWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    companion object {
        const val CHANNEL_ID = "tldl_download_channel"
        const val NOTIFICATION_ID = 2001
        const val KEY_PROGRESS = "progress"
        const val KEY_ERROR = "error"
        const val ERROR_NO_SPACE = "no_space"
        private const val KEY_MODEL_ID = "id"
        /** Not the progress notification, which WorkManager removes when the work ends. */
        private const val DONE_TAG = "done"
        private const val MAX_ATTEMPTS = 6

        fun uniqueWorkName(modelId: String): String = "download_$modelId"

        fun request(modelId: String): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .setInputData(workDataOf(KEY_MODEL_ID to modelId))
                .build()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val manager: NotificationManager?
        get() = applicationContext.getSystemService(NotificationManager::class.java)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val modelId = inputData.getString(KEY_MODEL_ID) ?: return@withContext Result.failure()
        val model = ModelManager(applicationContext).getAvailableModels().find { it.id == modelId }
            ?: return@withContext Result.failure()

        createNotificationChannel()
        val notificationId = NOTIFICATION_ID + (modelId.hashCode() and 0x7FFF)
        try {
            showProgress(notificationId, model, 0)
            val outcome = downloadModel(model) { percent ->
                setProgress(workDataOf(KEY_PROGRESS to percent))
                showProgress(notificationId, model, percent)
            }
            Log.d("ModelDownloadWorker", "Download of $modelId: $outcome (attempt $runAttemptCount)")
            when (outcome) {
                DownloadOutcome.DONE -> {
                    showDone(notificationId, model)
                    Result.success()
                }
                DownloadOutcome.RETRY -> if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()
                DownloadOutcome.FAILED -> Result.failure()
                DownloadOutcome.NO_SPACE -> Result.failure(workDataOf(KEY_ERROR to ERROR_NO_SPACE))
            }
        } finally {
            manager?.cancel(notificationId)
        }
    }

    /** One file after the other, skipping those already there; stops at the first that fails. */
    private suspend fun downloadModel(model: ModelInfo, onPercent: suspend (Int) -> Unit): DownloadOutcome {
        val modelDir = File(applicationContext.filesDir, "models/${model.id}").apply { mkdirs() }
        val expectedBytes = model.sizeMb * 1024 * 1024
        var finishedBytes = 0L
        var lastPercent = 0
        for (fileName in model.requiredFiles) {
            val target = File(modelDir, fileName)
            if (!target.exists()) {
                val outcome = downloadFile(client, model.downloadUrl + fileName, target) { done, total ->
                    val percent = downloadPercent(finishedBytes + done, expectedBytes, finishedBytes + total)
                    if (percent > lastPercent) {
                        lastPercent = percent
                        onPercent(percent)
                    }
                }
                if (outcome != DownloadOutcome.DONE) return outcome
            }
            finishedBytes += target.length()
        }
        return DownloadOutcome.DONE
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                applicationContext.getString(R.string.channel_download),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = applicationContext.getString(R.string.channel_download_description)
            }
            manager?.createNotificationChannel(channel)
        }
    }

    private suspend fun showProgress(notificationId: Int, model: ModelInfo, percent: Int) {
        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle(applicationContext.getString(R.string.download_in_progress_title))
            .setContentText(applicationContext.getString(R.string.download_in_progress_text, model.name, percent))
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent, percent == 0)
            .setOngoing(true)
            .build()

        manager?.notify(notificationId, notification)

        // Try setting WorkManager foreground if allowed, safely ignoring any OS restrictions
        try {
            val foregroundInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                ForegroundInfo(notificationId, notification)
            }
            setForeground(foregroundInfo)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // Ignore OS foreground service restrictions if invoked in background
        }
    }

    private fun showDone(notificationId: Int, model: ModelInfo) {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle(applicationContext.getString(R.string.download_done_title))
            .setContentText(applicationContext.getString(R.string.download_done_text, model.name))
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setAutoCancel(true)
            .build()

        manager?.notify(DONE_TAG, notificationId, notification)
    }
}
