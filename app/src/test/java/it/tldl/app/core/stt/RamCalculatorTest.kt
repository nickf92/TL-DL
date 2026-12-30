package it.tldl.app.core.stt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RamCalculatorTest {

    @Test
    fun `whether a model suits the phone depends on its total memory`() {
        val base = ModelInfo("base", "Base", ramRequiredMb = 600)
        val large = ModelInfo("large", "Large", ramRequiredMb = 1500)

        // A 3 GB phone reports a little less than 3 GB.
        assertTrue(RamCalculator.suitsDevice(base, 2800))
        assertFalse(RamCalculator.suitsDevice(large, 2800))
        assertTrue(RamCalculator.suitsDevice(large, 5600))
    }

    private val light = ModelInfo("light", "Light", ramRequiredMb = 600, italianErrorPercent = 20.0)
    private val medium = ModelInfo("medium", "Medium", ramRequiredMb = 1200, italianErrorPercent = 10.0)
    private val precise = ModelInfo("precise", "Precise", ramRequiredMb = 1100, italianErrorPercent = 4.0)
    private val best = ModelInfo("best", "Best", ramRequiredMb = 1500, italianErrorPercent = 3.0)
    private val models = listOf(light, medium, precise, best)

    @Test
    fun `the best model is the one with the fewest errors that suits the phone`() {
        assertEquals(best, RamCalculator.bestModel(models, 7500))
        assertEquals(precise, RamCalculator.bestModel(models, 3700))
        assertEquals(light, RamCalculator.bestModel(models, 1900))
    }

    @Test
    fun `with the same errors the smaller model wins`() {
        val smaller = best.copy(id = "smaller", sizeMb = 50)

        assertEquals(smaller, RamCalculator.bestModel(listOf(best, smaller), 7500))
    }

    @Test
    fun `when no model suits the phone the least demanding is the best`() {
        assertEquals(light, RamCalculator.bestModel(models, 1000))
        assertNull(RamCalculator.bestModel(emptyList(), 1000))
    }
}
