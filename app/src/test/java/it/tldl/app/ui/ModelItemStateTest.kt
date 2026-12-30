package it.tldl.app.ui

import androidx.work.WorkInfo
import it.tldl.app.core.stt.ModelDownloadWorker
import it.tldl.app.core.stt.ModelInfo
import it.tldl.app.core.stt.RamCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelItemStateTest {

    @Test
    fun testModelItemStateCalculatesIsSafeCorrectly() {
        val freeRam = 1000L
        val safeModel = ModelInfo("safe-m", "Safe Model", ramRequiredMb = 500)
        val unsafeModel = ModelInfo("unsafe-m", "Unsafe Model", ramRequiredMb = 1500)

        val isSafeModelSafe = RamCalculator.isSafeForDevice(safeModel, freeRam)
        val isUnsafeModelSafe = RamCalculator.isSafeForDevice(unsafeModel, freeRam)

        val safeState = ModelItemState(info = safeModel, isDownloaded = false, isSafe = isSafeModelSafe)
        val unsafeState = ModelItemState(info = unsafeModel, isDownloaded = false, isSafe = isUnsafeModelSafe)

        assertTrue(safeState.isSafe)
        assertFalse(unsafeState.isSafe)
    }

    private val model = ModelItemState(info = ModelInfo("m", "Model", ramRequiredMb = 500), isDownloaded = false)

    @Test
    fun `a running download shows its progress`() {
        val state = model.withDownload(modelDownload(WorkInfo.State.RUNNING, 38, null))

        assertTrue(state.isDownloading)
        assertFalse(state.isWaiting)
        assertEquals(38, state.downloadProgress)
    }

    @Test
    fun `a download without connection waits`() {
        val state = model.withDownload(modelDownload(WorkInfo.State.ENQUEUED, 0, null))

        assertTrue(state.isDownloading)
        assertTrue(state.isWaiting)
    }

    @Test
    fun `a failed download says why, and trying again clears it`() {
        val failed = model.withDownload(modelDownload(WorkInfo.State.FAILED, 0, null))
        val noSpace = model.withDownload(modelDownload(WorkInfo.State.FAILED, 0, ModelDownloadWorker.ERROR_NO_SPACE))

        assertEquals(ModelError.DOWNLOAD, failed.error)
        assertEquals(ModelError.NO_SPACE, noSpace.error)
        assertNull(failed.withDownload(modelDownload(WorkInfo.State.RUNNING, 0, null)).error)
    }

    @Test
    fun `a model on the phone ignores an old failure`() {
        val state = model.copy(isDownloaded = true).withDownload(modelDownload(WorkInfo.State.FAILED, 0, null))

        assertNull(state.error)
        assertFalse(state.isDownloading)
    }

    @Test
    fun `a replaced model is shown only while it is on the phone or on its way`() {
        val replaced = ModelItemState(info = model.info.copy(isReplaced = true), isDownloaded = false)

        assertTrue(model.isOffered)
        assertFalse(replaced.isOffered)
        assertTrue(replaced.copy(isDownloaded = true).isOffered)
        assertTrue(replaced.copy(isDownloading = true).isOffered)
    }
}
