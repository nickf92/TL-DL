package it.tldl.app.core.stt

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

enum class DownloadOutcome {
    DONE,
    /** The connection or the server failed for now: try again, from where it stopped. */
    RETRY,
    /** Trying again would not help. */
    FAILED,
    NO_SPACE,
}

/**
 * Downloads [file] into [target], going on from its ".tmp" file when an earlier attempt left one
 * and the server allows it. [target] appears only once complete and verified against the
 * catalog's hash. [onProgress] gets the bytes on disk.
 */
suspend fun downloadFile(
    client: OkHttpClient,
    file: ModelFile,
    target: File,
    onProgress: suspend (done: Long) -> Unit = {},
): DownloadOutcome {
    val temp = File(target.parentFile, "${target.name}.tmp")
    val saved = temp.length()
    // Complete, but the app was stopped before the check.
    if (saved == file.sizeBytes) return finishDownload(temp, target, file.sha256, isResumed = true)
    val request = Request.Builder()
        .url(file.url)
        .header("User-Agent", "TLDL-Android-App/1.0")
        // Compressed, the length would be unknown and the parts would not add up.
        .header("Accept-Encoding", "identity")
        .apply { if (saved > 0) header("Range", "bytes=$saved-") }
        .build()

    var isResumed = false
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

            isResumed = response.code == 206
            var done = if (isResumed) saved else 0L
            val body = response.body
            val length = body.contentLength()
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
                    onProgress(done)
                }
            }
        }
    } catch (e: IOException) {
        return DownloadOutcome.RETRY // the part saved so far stays for the next attempt
    }
    return finishDownload(temp, target, file.sha256, isResumed)
}

/** Turns [temp] into [target] if its content is the expected one, otherwise throws it away. */
private suspend fun finishDownload(temp: File, target: File, sha256: String, isResumed: Boolean): DownloadOutcome {
    if (sha256Of(temp) != sha256) {
        temp.delete()
        // Parts of two versions may have been joined: start over. A file wrong from the first
        // byte to the last would be wrong again, and it is large.
        return if (isResumed) DownloadOutcome.RETRY else DownloadOutcome.FAILED
    }
    return if (temp.renameTo(target)) DownloadOutcome.DONE else DownloadOutcome.RETRY
}

private suspend fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 16)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read == -1) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** Percentage of a whole model. 100 is left for when every file is there. */
fun downloadPercent(done: Long, total: Long): Int =
    (done * 100 / total).toInt().coerceIn(0, 99)
