package it.tldl.app.core.audio

import android.content.ContentResolver
import android.net.Uri
import android.webkit.MimeTypeMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Copies a shared audio into the app cache off the main thread: a long voice message or a slow
 * content provider would otherwise keep the share sheet from appearing.
 */
object SharedAudioImporter {

    const val CACHE_PREFIX = "input_audio_"

    /**
     * The cache file that [import] will write for an audio of [mimeType]. A new name every time:
     * audios shared together are copied at the same time.
     */
    fun cacheFileFor(cacheDir: File, mimeType: String?): File {
        val extension = mimeType?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: "audio"
        return File(cacheDir, "$CACHE_PREFIX${UUID.randomUUID()}.$extension")
    }

    /**
     * Copies [uri] into [target]. Throws [IOException] when the audio cannot be read;
     * a partial copy is deleted, also when cancelled.
     */
    suspend fun import(
        resolver: ContentResolver,
        uri: Uri,
        target: File,
        dispatcher: CoroutineDispatcher = Dispatchers.IO
    ): File = try {
        withContext(dispatcher) {
            val input = resolver.openInputStream(uri) ?: throw IOException("Audio non leggibile: $uri")
            input.use { source ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        ensureActive()
                        val read = source.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                    }
                }
            }
        }
        target
    } catch (e: Exception) {
        // Outside withContext, which also throws when cancelled just after the last byte.
        target.delete()
        throw if (e is IOException || e is CancellationException) e else IOException(e.message, e)
    }

    /** How long a copied audio may stay in the cache once nobody plays it back. */
    const val ORPHAN_MAX_AGE_MS = 60 * 60 * 1000L

    /**
     * The copied audio at [path], only if this importer wrote it: the share activity is exported,
     * so a path from an intent must never reach a file outside the copies in the cache.
     */
    fun ownedAudio(cacheDir: File, path: String?): File? {
        if (path.isNullOrEmpty()) return null
        val file = File(path)
        val inCache = file.canonicalFile.parentFile == cacheDir.canonicalFile
        return if (inCache && file.name.startsWith(CACHE_PREFIX)) file else null
    }

    /** The copies in the cache, whatever their age. */
    fun copies(cacheDir: File): List<File> =
        cacheDir.listFiles { f -> f.isFile && f.name.startsWith(CACHE_PREFIX) }.orEmpty().toList()

    /**
     * Deletes the copies older than [maxAgeMs]: left by a sheet closed during the transcription
     * or by a killed process.
     */
    fun deleteOrphans(cacheDir: File, now: Long = System.currentTimeMillis(), maxAgeMs: Long = ORPHAN_MAX_AGE_MS): Int =
        copies(cacheDir).filter { now - it.lastModified() > maxAgeMs }.count { it.delete() }
}
