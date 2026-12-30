package it.tldl.app.ui

import android.app.Application
import android.net.ConnectivityManager
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.*
import it.tldl.app.core.service.NotificationText
import it.tldl.app.core.stt.ModelCategory
import it.tldl.app.core.stt.ModelDownloadWorker
import it.tldl.app.core.stt.ModelInfo
import it.tldl.app.core.stt.ModelManager
import it.tldl.app.core.stt.RamCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class ModelItemState(
    val info: ModelInfo,
    val isDownloaded: Boolean,
    val isSelected: Boolean = false,
    val isDownloading: Boolean = false,
    /** Asked for, but not running: no connection, or waiting to try again. */
    val isWaiting: Boolean = false,
    /** Waiting, and allowed to go on only with Wi-Fi. */
    val needsWifi: Boolean = false,
    val downloadProgress: Int = 0,
    val isSafe: Boolean = true,
    /** The best model of the catalog for this phone. */
    val isRecommended: Boolean = false,
    val error: ModelError? = null
)

enum class ModelError { DOWNLOAD, NO_SPACE }

/** A download that is under way or failed. */
data class ModelDownload(
    val isActive: Boolean,
    val isWaiting: Boolean = false,
    val needsWifi: Boolean = false,
    val progress: Int = 0,
    val error: ModelError? = null,
)

/** What a download in [state] looks like to the user; [needsWifi] when mobile data was not agreed to. */
fun modelDownload(state: WorkInfo.State, progress: Int, error: String?, needsWifi: Boolean = false): ModelDownload = when (state) {
    WorkInfo.State.RUNNING -> ModelDownload(isActive = true, progress = progress)
    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> ModelDownload(isActive = true, isWaiting = true, needsWifi = needsWifi)
    WorkInfo.State.FAILED -> ModelDownload(
        isActive = false,
        error = if (error == ModelDownloadWorker.ERROR_NO_SPACE) ModelError.NO_SPACE else ModelError.DOWNLOAD
    )
    WorkInfo.State.SUCCEEDED, WorkInfo.State.CANCELLED -> ModelDownload(isActive = false)
}

/** Whether the settings show this model: one replaced by a better one only while it is on the phone. */
val ModelItemState.isOffered: Boolean
    get() = !info.isReplaced || isDownloaded || isDownloading

/** This model with its [download], if any; one already on the phone has nothing to show. */
fun ModelItemState.withDownload(download: ModelDownload?): ModelItemState =
    if (isDownloaded || download == null) copy(isDownloading = false, isWaiting = false, needsWifi = false, downloadProgress = 0, error = null)
    else copy(
        isDownloading = download.isActive,
        isWaiting = download.isWaiting,
        needsWifi = download.needsWifi,
        downloadProgress = download.progress,
        error = download.error
    )

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val modelManager = ModelManager(application)
    private val workManager = WorkManager.getInstance(application)

    private val _transcriptionModels = MutableStateFlow<List<ModelItemState>>(emptyList())
    val transcriptionModels = _transcriptionModels.asStateFlow()

    private val _cleaningModels = MutableStateFlow<List<ModelItemState>>(emptyList())
    val cleaningModels = _cleaningModels.asStateFlow()

    private val _selectedTextCleanerId = MutableStateFlow("rules")
    val selectedTextCleanerId = _selectedTextCleanerId.asStateFlow()

    /** Room left on the phone for the models. */
    private val _freeStorageMb = MutableStateFlow(0L)
    val freeStorageMb = _freeStorageMb.asStateFlow()

    private val _isTextCleanerEnabled = MutableStateFlow(false)
    val isTextCleanerEnabled = _isTextCleanerEnabled.asStateFlow()

    private val _isHistoryOptInEnabled = MutableStateFlow(false)
    val isHistoryOptInEnabled = _isHistoryOptInEnabled.asStateFlow()

    /** Whether the saved history can be read now: unavailable is not the same as empty. */
    private val _historyAvailability = MutableStateFlow(it.tldl.app.core.database.HistoryAvailability.AVAILABLE)
    val historyAvailability = _historyAvailability.asStateFlow()

    private val _historyItems = MutableStateFlow<List<it.tldl.app.core.database.TranscriptionEntity>>(emptyList())
    val historyItems = _historyItems.asStateFlow()

    private val _transcriptionLanguage = MutableStateFlow(modelManager.getTranscriptionLanguage())
    val transcriptionLanguage = _transcriptionLanguage.asStateFlow()

    private val _showsNotificationText = MutableStateFlow(NotificationText.isShown(application))
    val showsNotificationText = _showsNotificationText.asStateFlow()

    /** Null until the phone has been checked. */
    private val _hasActiveSTTModel = MutableStateFlow<Boolean?>(null)
    val hasActiveSTTModel = _hasActiveSTTModel.asStateFlow()

    private val prefs = application.getSharedPreferences("tldl_prefs", android.content.Context.MODE_PRIVATE)

    /** The download of each model that has one, as WorkManager knows it, also from before this screen. */
    private var downloads = emptyMap<String, ModelDownload>()

    init {
        _isTextCleanerEnabled.value = modelManager.isTextCleanerEnabled()
        _isHistoryOptInEnabled.value = prefs.getBoolean("enable_history_opt_in", false)
        refreshModels()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { modelManager.getAvailableModels() }.forEach { followDownload(it) }
        }
        loadHistory()
    }

    fun toggleTextCleaner(enabled: Boolean) {
        modelManager.setTextCleanerEnabled(enabled)
        _isTextCleanerEnabled.value = enabled
    }

    fun setTranscriptionLanguage(language: String) {
        modelManager.setTranscriptionLanguage(language)
        _transcriptionLanguage.value = language
    }

    fun setShowsNotificationText(shown: Boolean) {
        NotificationText.setShown(getApplication(), shown)
        _showsNotificationText.value = shown
    }

    /** Whether turning the history off must ask what to do with the saved transcriptions. */
    fun hasSavedHistory(): Boolean = try {
        it.tldl.app.core.database.HistoryRepository.getInstance(getApplication()).hasSavedHistory()
    } catch (t: Throwable) {
        false
    }

    /** Turns the history off, deleting the saved transcriptions or keeping them hidden. */
    fun disableHistory(deleteSaved: Boolean) {
        prefs.edit().putBoolean("enable_history_opt_in", false).apply()
        _isHistoryOptInEnabled.value = false
        viewModelScope.launch {
            try {
                val repo = it.tldl.app.core.database.HistoryRepository.getInstance(getApplication())
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    repo.disablePersistentHistory(deleteSaved)
                }
            } catch (t: Throwable) {
                Log.e("SettingsViewModel", "Failed to disable history", t)
            }
            loadHistory()
        }
    }

    fun toggleHistoryOptIn(enabled: Boolean) {
        prefs.edit().putBoolean("enable_history_opt_in", enabled).apply()
        _isHistoryOptInEnabled.value = enabled
        loadHistory()
    }

    private var historyJob: kotlinx.coroutines.Job? = null

    fun loadHistory() {
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            try {
                val repo = it.tldl.app.core.database.HistoryRepository.getInstance(getApplication())
                repo.isOptInEnabled = _isHistoryOptInEnabled.value
                // Opens the encrypted database the first time.
                val flow = withContext(Dispatchers.IO) {
                    try {
                        repo.saveSessionTranscriptions()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        // The saved history is shown anyway; those in memory are tried again next time.
                        Log.e("SettingsViewModel", "Failed to save the transcriptions in memory", t)
                    }
                    repo.getHistoryFlow()
                }
                // Followed, not read once: a save can fail later.
                launch {
                    repo.availability.collect { availability ->
                        _historyAvailability.value =
                            if (_isHistoryOptInEnabled.value) availability
                            else it.tldl.app.core.database.HistoryAvailability.AVAILABLE
                    }
                }
                flow.collect { items ->
                    _historyItems.value = items
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e("SettingsViewModel", "Failed to load history", t)
                _historyAvailability.value = it.tldl.app.core.database.HistoryAvailability.UNAVAILABLE
            }
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch {
            try {
                val repo = it.tldl.app.core.database.HistoryRepository.getInstance(getApplication())
                repo.deleteTranscription(id)
            } catch (t: Throwable) {
                Log.e("SettingsViewModel", "Failed to delete history item", t)
            }
        }
    }

    /**
     * Deletes the saved history that can no longer be decrypted, with its key, and starts
     * a new encrypted one. Only on the user's explicit request.
     */
    fun resetUnreadableHistory() {
        viewModelScope.launch {
            try {
                val repo = it.tldl.app.core.database.HistoryRepository.getInstance(getApplication())
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { repo.resetPersistentHistory() }
            } catch (t: Throwable) {
                Log.e("SettingsViewModel", "Failed to reset history", t)
            }
            loadHistory()
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            try {
                val repo = it.tldl.app.core.database.HistoryRepository.getInstance(getApplication())
                withContext(Dispatchers.IO) { repo.clearAllTranscriptions() }
                loadHistory() // not after a failure: it would hide the warning
            } catch (t: Throwable) {
                Log.e("SettingsViewModel", "Failed to clear history", t)
            }
        }
    }

    private var refreshJob: kotlinx.coroutines.Job? = null

    fun refreshModels() {
        // A newer refresh replaces the one under way: an older result never overwrites it.
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val (states, cleanerId, freeMb) = withContext(Dispatchers.IO) {
                val cleanerId = modelManager.getSelectedTextCleanerId()
                val freeMb = getApplication<Application>().filesDir.usableSpace / (1024 * 1024)
                Triple(readModels(cleanerId), cleanerId, freeMb)
            }
            _freeStorageMb.value = freeMb
            _selectedTextCleanerId.value = cleanerId

            val allStates = states.map { it.withDownload(downloads[it.info.id]) }
            _transcriptionModels.value = allStates.filter { it.info.category == ModelCategory.TRANSCRIPTION && it.isOffered }
            _cleaningModels.value = allStates.filter { it.info.category == ModelCategory.TEXT_CLEANING }
            _hasActiveSTTModel.value = allStates.any { it.info.category == ModelCategory.TRANSCRIPTION && it.isSelected }
        }
    }

    /** Every model of the catalog as it is on the phone. Reads the disk. */
    private fun readModels(activeCleanerId: String): List<ModelItemState> {
        val available = modelManager.getAvailableModels()
        val activeSTT = modelManager.getActiveModel()
        val totalRam = RamCalculator.getTotalRamMb(getApplication())
        val offered = available.filter { it.category == ModelCategory.TRANSCRIPTION && !it.isReplaced }
        val recommended = RamCalculator.bestModel(offered, totalRam)
        return available.map { info ->
            val downloaded = modelManager.isModelDownloaded(info.id)
            val activeId = if (info.category == ModelCategory.TRANSCRIPTION) activeSTT?.id else activeCleanerId
            ModelItemState(
                info = info,
                isDownloaded = downloaded,
                isSelected = downloaded && activeId == info.id,
                isSafe = RamCalculator.suitsDevice(info, totalRam),
                isRecommended = info.id == recommended?.id
            )
        }
    }

    private suspend fun isDownloaded(modelId: String): Boolean =
        withContext(Dispatchers.IO) { modelManager.isModelDownloaded(modelId) }

    fun selectModel(modelId: String) {
        viewModelScope.launch {
            if (isDownloaded(modelId)) {
                modelManager.setSelectedModel(modelId)
                refreshModels()
            }
        }
    }

    fun selectTextCleaner(cleanerId: String) {
        viewModelScope.launch {
            if (cleanerId == "rules" || isDownloaded(cleanerId)) {
                modelManager.setSelectedTextCleanerId(cleanerId)
                refreshModels()
            }
        }
    }

    fun deleteModel(modelId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { modelManager.deleteModel(modelId) }
            refreshModels()
        }
    }

    private fun followDownload(model: ModelInfo) {
        viewModelScope.launch {
            workManager.getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.uniqueWorkName(model.id)).collect { infos ->
                val info = infos.firstOrNull { !it.state.isFinished } ?: infos.firstOrNull { it.state == WorkInfo.State.FAILED }
                if (info == null) {
                    // None, finished or cancelled: what counts is what is on the phone.
                    downloads = downloads - model.id
                    refreshModels()
                } else {
                    downloads = downloads + (model.id to modelDownload(
                        info.state,
                        info.progress.getInt(ModelDownloadWorker.KEY_PROGRESS, 0),
                        info.outputData.getString(ModelDownloadWorker.KEY_ERROR),
                        needsWifi = info.constraints.requiredNetworkType == NetworkType.UNMETERED
                    ))
                    _transcriptionModels.value = _transcriptionModels.value.map { it.withDownload(downloads[it.info.id]) }
                    _cleaningModels.value = _cleaningModels.value.map { it.withDownload(downloads[it.info.id]) }
                }
            }
        }
    }

    /** Whether a download now would use mobile data, or there is no connection to tell. */
    fun isOnMeteredNetwork(): Boolean =
        getApplication<Application>().getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true

    /** Without [allowMobileData] the download stops when the Wi-Fi goes, and waits for it. */
    fun downloadModel(model: ModelInfo, allowMobileData: Boolean) {
        viewModelScope.launch {
            if (isDownloaded(model.id)) return@launch
            // KEEP: asking again never restarts a download under way.
            workManager.enqueueUniqueWork(
                ModelDownloadWorker.uniqueWorkName(model.id),
                ExistingWorkPolicy.KEEP,
                ModelDownloadWorker.request(model.id, allowMobileData)
            )
        }
    }

    /** Stops the download and frees the space it took. */
    fun cancelDownload(modelId: String) {
        viewModelScope.launch {
            workManager.cancelUniqueWork(ModelDownloadWorker.uniqueWorkName(modelId)).await()
            withContext(Dispatchers.IO) { modelManager.deleteModel(modelId) }
            refreshModels()
        }
    }
}
