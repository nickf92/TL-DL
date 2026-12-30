package it.tldl.app.core.stt

import androidx.compose.runtime.Immutable
import java.io.File

enum class ModelType {
    WHISPER,
    PARAKEET
}

enum class ModelCategory {
    TRANSCRIPTION,
    TEXT_CLEANING
}

/** What a file is for the STT engine. */
enum class ModelFileRole {
    ENCODER,
    /** Loaded by the encoder itself, which looks for this name in its own folder. */
    ENCODER_WEIGHTS,
    DECODER,
    JOINER,
    TOKENS
}

data class ModelFile(
    val role: ModelFileRole,
    val name: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
)

/** A downloaded model, ready for the STT engine: its type and where each of its files is. */
data class InstalledModel(
    val type: ModelType,
    val files: Map<ModelFileRole, File>,
)

@Immutable
data class ModelInfo(
    val id: String,
    val name: String,
    val ramRequiredMb: Long,
    val sizeMb: Long = 100,
    val engine: String = "sherpa-onnx",
    val type: ModelType = ModelType.WHISPER,
    val category: ModelCategory = ModelCategory.TRANSCRIPTION,
    /** Words wrong out of 100 in Italian, always measured with scripts/measure_italian.py. */
    val italianErrorPercent: Double = 100.0,
    /** A better model took its place: offered no more, but whoever has it keeps it. */
    val isReplaced: Boolean = false,
    val files: List<ModelFile> = emptyList(),
    /** One line on what the model is good at, shown under its name. */
    val description: String = "",
)
