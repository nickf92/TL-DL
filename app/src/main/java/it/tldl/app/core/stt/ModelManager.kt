package it.tldl.app.core.stt

import android.content.Context
import java.io.File

class ModelManager(private val context: Context) {

    private val modelsDir = File(context.filesDir, "models")
    private val prefs = context.getSharedPreferences("tldl_prefs", Context.MODE_PRIVATE)

    init {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        // Free the space taken by text-cleaning models that are no longer offered.
        RETIRED_MODEL_IDS.forEach { File(modelsDir, it).deleteRecursively() }
    }

    private companion object {
        val RETIRED_MODEL_IDS = listOf("punct-onnx", "smollm-onnx")
    }

    private val catalog by lazy { ModelCatalog.load(context) }

    fun getAvailableModels(): List<ModelInfo> = catalog

    fun isModelDownloaded(modelId: String): Boolean {
        val modelFolder = File(modelsDir, modelId)
        val info = getAvailableModels().find { it.id == modelId } ?: return false
        return info.files.all { File(modelFolder, it.name).exists() }
    }

    /** [model] as the STT engine needs it, or null when it is not downloaded. */
    fun getInstalledModel(model: ModelInfo): InstalledModel? {
        if (!isModelDownloaded(model.id)) return null
        val modelFolder = File(modelsDir, model.id)
        return InstalledModel(model.type, model.files.associate { it.role to File(modelFolder, it.name) })
    }

    fun isTextCleanerEnabled(): Boolean {
        return prefs.getBoolean("enable_text_cleaner", false)
    }

    fun setTextCleanerEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("enable_text_cleaner", enabled).apply()
    }

    /** Whisper language code; an empty string lets Whisper detect the language. */
    fun getTranscriptionLanguage(): String {
        return prefs.getString("transcription_language", DEFAULT_TRANSCRIPTION_LANGUAGE) ?: DEFAULT_TRANSCRIPTION_LANGUAGE
    }

    fun setTranscriptionLanguage(language: String) {
        prefs.edit().putString("transcription_language", language).apply()
    }

    fun getSelectedModelId(): String? {
        return prefs.getString("selected_model_id", null)
    }

    fun setSelectedModel(modelId: String) {
        prefs.edit().putString("selected_model_id", modelId).apply()
    }

    fun getSelectedTextCleanerId(): String {
        val id = prefs.getString("selected_text_cleaner_id", "rules") ?: "rules"
        // Cleaners that were removed from the catalog fall back to the rule-based engine.
        return if (getAvailableModels().any { it.id == id }) id else "rules"
    }

    fun setSelectedTextCleanerId(cleanerId: String) {
        prefs.edit().putString("selected_text_cleaner_id", cleanerId).apply()
    }

    fun deleteModel(modelId: String): Boolean {
        val modelFolder = File(modelsDir, modelId)
        val success = if (modelFolder.exists()) modelFolder.deleteRecursively() else false
        if (getSelectedModelId() == modelId) {
            prefs.edit().remove("selected_model_id").apply()
        }
        if (getSelectedTextCleanerId() == modelId) {
            prefs.edit().putString("selected_text_cleaner_id", "rules").apply()
        }
        return success
    }

    fun getActiveModel(): ModelInfo? {
        val selectedId = getSelectedModelId()
        if (selectedId != null && isModelDownloaded(selectedId)) {
            getAvailableModels().find { it.id == selectedId }?.let { return it }
        }

        val downloaded = getAvailableModels()
            .filter { it.category == ModelCategory.TRANSCRIPTION }
            .filter { isModelDownloaded(it.id) }
            
        if (downloaded.isEmpty()) return null

        val freeRam = RamCalculator.getAvailableRamMb(context)
        return RamCalculator.selectSmartDefaultModel(downloaded, freeRam) ?: downloaded.first()
    }
}

const val DEFAULT_TRANSCRIPTION_LANGUAGE = "it"

/** Languages offered in the settings: Whisper code to display name. */
val TRANSCRIPTION_LANGUAGES = listOf(
    "" to "Rilevamento automatico",
    "it" to "Italiano",
    "en" to "Inglese",
    "es" to "Spagnolo",
    "fr" to "Francese",
    "de" to "Tedesco"
)
