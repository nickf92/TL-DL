package it.tldl.app.core.stt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ModelCatalogTest {

    private val models = ModelCatalog.load(RuntimeEnvironment.getApplication())

    @Test
    fun `the ids of the models on users' phones stay in the catalog`() {
        assertTrue(models.map { it.id }.containsAll(listOf("whisper-base", "whisper-small", "parakeet-tdt-v3")))
        assertEquals(models.size, models.distinctBy { it.id }.size)
    }

    @Test
    fun `every model has what the recommendation is computed from`() {
        for (model in models) {
            assertTrue(model.id, model.ramRequiredMb > 0)
            assertTrue(model.id, model.italianErrorPercent > 0 && model.italianErrorPercent < 100)
        }
    }

    @Test
    fun `Parakeet v3 is the only replaced model`() {
        assertEquals(listOf("parakeet-tdt-v3"), models.filter { it.isReplaced }.map { it.id })
    }

    @Test
    fun `every model has the files its type needs`() {
        for (model in models) {
            val needed = when (model.type) {
                ModelType.WHISPER -> listOf(ModelFileRole.ENCODER, ModelFileRole.DECODER, ModelFileRole.TOKENS)
                ModelType.PARAKEET -> listOf(ModelFileRole.ENCODER, ModelFileRole.DECODER, ModelFileRole.JOINER, ModelFileRole.TOKENS)
            }
            val roles = model.files.map { it.role }
            // The weights are apart only in some models.
            assertEquals(model.id, needed.toSet(), roles.toSet() - ModelFileRole.ENCODER_WEIGHTS)
            assertEquals(model.id, roles.distinct(), roles)
        }
    }

    @Test
    fun `every file comes from a fixed revision and can be verified`() {
        val url = Regex("https://huggingface\\.co/[^/]+/[^/]+/resolve/[0-9a-f]{40}/.+")
        for (file in models.flatMap { it.files }) {
            assertTrue(file.url, url.matches(file.url) && file.url.endsWith("/" + file.name))
            assertTrue(file.name, Regex("[0-9a-f]{64}").matches(file.sha256))
            assertTrue(file.name, file.sizeBytes > 0)
        }
    }

    @Test
    fun `the size shown is the one of all the files`() {
        assertEquals(listOf(160L, 375L, 388L, 671L, 671L), models.map { it.sizeMb })
    }
}
