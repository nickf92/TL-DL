package it.tldl.app.core.stt

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileDownloadTest {

    @get:Rule val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val client = OkHttpClient()
    private lateinit var target: File
    private lateinit var temp: File

    @Before
    fun setUp() {
        server.start()
        target = File(folder.root, "model.onnx")
        temp = File(folder.root, "model.onnx.tmp")
    }

    @After
    fun tearDown() = server.shutdown()

    /** Downloads a file that the catalog describes as "0123456789". */
    private fun download(): DownloadOutcome = runBlocking {
        val file = ModelFile(
            role = ModelFileRole.ENCODER,
            name = "model.onnx",
            url = server.url("/model.onnx").toString(),
            sizeBytes = 10,
            sha256 = "84d89877f0d4041efb6bf91a16f0248f2fd573e6af05c19f96bedb9f882f7882",
        )
        downloadFile(client, file, target)
    }

    @Test
    fun `a complete download leaves only the file`() {
        server.enqueue(MockResponse().setBody("0123456789"))

        assertEquals(DownloadOutcome.DONE, download())

        assertEquals("0123456789", target.readText())
        assertFalse(temp.exists())
        assertNull(server.takeRequest().getHeader("Range"))
    }

    @Test
    fun `an interrupted download goes on from where it stopped`() {
        temp.writeText("01234")
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 5-9/10").setBody("56789"))

        assertEquals(DownloadOutcome.DONE, download())

        assertEquals("bytes=5-", server.takeRequest().getHeader("Range"))
        assertEquals("0123456789", target.readText())
    }

    @Test
    fun `a server that sends the whole file again replaces the part saved`() {
        temp.writeText("xxxxx")
        server.enqueue(MockResponse().setBody("0123456789"))

        assertEquals(DownloadOutcome.DONE, download())

        assertEquals("0123456789", target.readText())
    }

    @Test
    fun `a part that does not match the file on the server is thrown away`() {
        temp.writeText("too long for the file")
        server.enqueue(MockResponse().setResponseCode(416))

        assertEquals(DownloadOutcome.RETRY, download())

        assertFalse(temp.exists())
    }

    @Test
    fun `a file with the wrong content is thrown away and not downloaded again`() {
        server.enqueue(MockResponse().setBody("012345678X"))

        assertEquals(DownloadOutcome.FAILED, download())

        assertFalse(target.exists())
        assertFalse(temp.exists())
    }

    @Test
    fun `a part of another version makes the download start over`() {
        temp.writeText("xxxxx")
        server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 5-9/10").setBody("56789"))
        server.enqueue(MockResponse().setBody("0123456789"))

        assertEquals(DownloadOutcome.RETRY, download())
        assertFalse(target.exists())
        assertFalse(temp.exists())

        assertEquals(DownloadOutcome.DONE, download())
        assertEquals("0123456789", target.readText())
    }

    @Test
    fun `a download stopped just before the check needs no network`() {
        temp.writeText("0123456789")

        assertEquals(DownloadOutcome.DONE, download())

        assertEquals("0123456789", target.readText())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a lost connection is tried again and never shows a partial file`() {
        server.enqueue(MockResponse().setBody("0".repeat(200_000)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))

        assertEquals(DownloadOutcome.RETRY, download())

        assertFalse(target.exists())
    }

    @Test
    fun `only errors that may pass are tried again`() {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(404))

        assertEquals(DownloadOutcome.RETRY, download())
        assertEquals(DownloadOutcome.FAILED, download())
        assertFalse(target.exists())
    }

    @Test
    fun `the percentage covers the whole model and leaves 100 for the end`() {
        assertEquals(0, downloadPercent(0, 200))
        assertEquals(40, downloadPercent(80, 200))
        assertEquals(99, downloadPercent(200, 200))
    }
}
