package it.tldl.app.core.stt

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

enum class DownloadOutcome {
    DONE,
    /** The connection or the server failed for now: try again, from where it stopped. */
    RETRY,
    /** Trying again would not help. */
    FAILED,
    NO_SPACE,
}

/**
 * Downloads [url] into [target], going on from its ".tmp" file when an earlier attempt left one
 * and the server allows it. [target] appears only once complete. [onProgress] gets the bytes
 * on disk and the length of the file, -1 when unknown.
 */
suspend fun downloadFile(
    client: OkHttpClient,
    url: String,
    target: File,
    onProgress: suspend (done: Long, total: Long) -> Unit = { _, _ -> },
): DownloadOutcome {
    val temp = File(target.parentFile, "${target.name}.tmp")
    val saved = temp.length()
    val request = Request.Builder()
        .url(url)
        .header("User-Agent", "TLDL-Android-App/1.0")
        // Compressed, the length would be unknown and the parts would not add up.
        .header("Accept-Encoding", "identity")
        .apply { if (saved > 0) header("Range", "bytes=$saved-") }
        .build()

    try {
        client.newCall(request).execute().use { response ->
            if (response.code == 416) {
                // The part saved does not match the file on the server: start over.
                temp.delete()
                return DownloadOutcome.RETRY
            }
            if (!response.isSuccessful) {
                val isTemporary = response.code >= 500 || response.code == 408 || response.code == 429
                return if (isTemporary) DownloadOutcome.RETRY else DownloadOutcome.FAILED
            }

            val isResumed = response.code == 206
            var done = if (isResumed) saved else 0L
            val body = response.body
            val length = body.contentLength()
            val total = if (length >= 0) done + length else -1L
            if (length > (target.parentFile?.usableSpace ?: Long.MAX_VALUE)) return DownloadOutcome.NO_SPACE

            FileOutputStream(temp, isResumed).use { output ->
                val input = body.byteStream()
                val buffer = ByteArray(32768)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    done += read
                    onProgress(done, total)
                }
            }
        }
    } catch (e: IOException) {
        return DownloadOutcome.RETRY // the part saved so far stays for the next attempt
    }
    return if (temp.renameTo(target)) DownloadOutcome.DONE else DownloadOutcome.RETRY
}

/**
 * Percentage of a whole model: [done] bytes out of the size the catalog expects, or of
 * [knownTotal], the bytes known so far, if larger. 100 is left for when every file is there.
 */
fun downloadPercent(done: Long, expectedTotal: Long, knownTotal: Long): Int =
    (done * 100 / maxOf(expectedTotal, knownTotal, 1L)).toInt().coerceIn(0, 99)
