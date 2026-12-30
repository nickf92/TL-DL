package it.tldl.app.core.stt

import android.app.ActivityManager
import android.content.Context

object RamCalculator {
    fun getTotalRamMb(context: Context): Long {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)
        return memoryInfo.totalMem / (1024 * 1024)
    }

    /**
     * Whether [model] runs well on a phone with [totalRamMb] of memory. The total and not what is
     * free now: the answer is about the phone, and must not change with the apps open.
     */
    fun suitsDevice(model: ModelInfo, totalRamMb: Long): Boolean {
        return model.ramRequiredMb <= totalRamMb * 0.4
    }

    /**
     * The best of [models] for a phone with [totalRamMb] of memory: among those that suit it, the
     * one with the fewest errors, the smaller if equal. When none suits it, the least demanding.
     */
    fun bestModel(models: List<ModelInfo>, totalRamMb: Long): ModelInfo? =
        models.filter { suitsDevice(it, totalRamMb) }
            .minWithOrNull(compareBy({ it.italianErrorPercent }, { it.sizeMb }))
            ?: models.minByOrNull { it.ramRequiredMb }
}
