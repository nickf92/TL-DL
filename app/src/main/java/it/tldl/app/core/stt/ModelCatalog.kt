package it.tldl.app.core.stt

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** The models the app offers, described in assets/bundled_manifest.json. */
object ModelCatalog {
    private const val MANIFEST_ASSET = "bundled_manifest.json"

    fun load(context: Context): List<ModelInfo> =
        parse(context.assets.open(MANIFEST_ASSET).bufferedReader().use { it.readText() })

    internal fun parse(json: String): List<ModelInfo> = JSONArray(json).objects().map { model ->
        // A fixed revision: the files stay the ones the app was tested with.
        val baseUrl = "https://huggingface.co/${model.getString("repository")}/resolve/${model.getString("revision")}/"
        val files = model.getJSONArray("files").objects().map { file ->
            ModelFile(
                role = ModelFileRole.valueOf(file.getString("role").uppercase()),
                name = file.getString("name"),
                url = baseUrl + file.getString("name"),
                sizeBytes = file.getLong("sizeBytes"),
                sha256 = file.getString("sha256"),
            )
        }
        ModelInfo(
            id = model.getString("id"),
            name = model.getString("name"),
            description = model.getString("description"),
            type = ModelType.valueOf(model.getString("type").uppercase()),
            ramRequiredMb = model.getLong("ramRequiredMb"),
            sizeMb = files.sumOf { it.sizeBytes } / 1_000_000,
            italianErrorPercent = model.getDouble("italianErrorPercent"),
            isReplaced = model.optBoolean("replaced"),
            files = files,
        )
    }

    private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
}
