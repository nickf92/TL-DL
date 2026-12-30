package it.tldl.app.ui

import it.tldl.app.core.stt.ModelCatalog
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class LicensesTest {

    private val licenses = readLicenses(RuntimeEnvironment.getApplication())

    @Test
    fun `every model of the catalog is credited`() {
        for (model in ModelCatalog.load(RuntimeEnvironment.getApplication())) {
            // "Whisper Base e Small": the family and the variant, not always next to each other.
            for (word in model.name.split(" ")) assertTrue("${model.name}: $word", word in licenses)
        }
    }

    @Test
    fun `the libraries and the full texts of their licenses are there`() {
        val expected = listOf(
            "Silero VAD", "ONNX Runtime", "SQLCipher", "sherpa-onnx", "OkHttp",
            "Permission is hereby granted", "ZETETIC LLC", "Apache License", "GNU GENERAL PUBLIC LICENSE",
        )
        for (text in expected) assertTrue(text, text in licenses)
    }
}
