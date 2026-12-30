package it.tldl.app.core.stt

import androidx.work.NetworkType
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelDownloadRequestTest {

    private fun network(allowMobileData: Boolean) =
        ModelDownloadWorker.request("m", allowMobileData).workSpec.constraints.requiredNetworkType

    @Test
    fun `a download started with Wi-Fi never moves to mobile data`() {
        assertEquals(NetworkType.UNMETERED, network(allowMobileData = false))
    }

    @Test
    fun `a download agreed to without Wi-Fi uses any connection`() {
        assertEquals(NetworkType.CONNECTED, network(allowMobileData = true))
    }
}
