package com.aeswox.arcmusic.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream

sealed class AutoArtworkSource {
    data class LocalImageFile(val filePath: String) : AutoArtworkSource()
    data class EmbeddedAudioArt(val audioFilePath: String) : AutoArtworkSource()
    data class ContentUriProxy(val uriString: String) : AutoArtworkSource()
}

/**
 * Bounded in-memory allow-list of artwork sources exposed to Android Auto via [AutoArtworkProvider].
 * Only explicitly registered keys can be opened, preventing arbitrary filesystem reads and keeping
 * ContentProvider startup free of Room/Hilt initialization.
 */
object AutoArtworkRegistry {
    private const val MAX_ENTRIES = 500
    private val safeKeyRegex = Regex("^[A-Za-z0-9_-]{1,200}$")

    private val entries = object : LinkedHashMap<String, AutoArtworkSource>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AutoArtworkSource>?): Boolean {
            return size > MAX_ENTRIES
        }
    }

    @Synchronized
    fun register(key: String, source: AutoArtworkSource): Boolean {
        if (!safeKeyRegex.matches(key)) return false
        entries[key] = source
        return true
    }

    @Synchronized
    fun resolve(key: String): AutoArtworkSource? {
        if (!safeKeyRegex.matches(key)) return null
        return entries[key]
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    fun buildContentUriString(packageName: String, key: String): String =
        "content://$packageName.auto.artwork/art/$key"

    fun registerAndBuildUri(packageName: String, key: String, source: AutoArtworkSource): Uri? {
        if (!register(key, source)) return null
        return runCatching { Uri.parse(buildContentUriString(packageName, key)) }.getOrNull()
    }
}

/**
 * Read-only ContentProvider that proxies allow-listed local images, custom picker URIs, and
 * embedded audio cover art so Android Auto can render them across process boundaries.
 */
class AutoArtworkProvider : ContentProvider() {

    companion object {
        private const val TAG = "AutoArtworkProvider"
        private const val CACHE_DIR_NAME = "auto_art"
        private const val MAX_CACHED_FILES = 80
        private const val MAX_COPY_BYTES = 5L * 1024L * 1024L
    }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = "image/jpeg"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") {
            throw FileNotFoundException("Read-only provider")
        }
        val segments = uri.pathSegments
        if (segments.size != 2 || segments[0] != "art") {
            throw FileNotFoundException("Invalid artwork URI")
        }
        val key = segments[1]
        val source = AutoArtworkRegistry.resolve(key)
            ?: throw FileNotFoundException("Artwork key not registered")

        return try {
            when (source) {
                is AutoArtworkSource.LocalImageFile -> {
                    val file = File(source.filePath)
                    if (!file.exists() || !file.isFile) {
                        throw FileNotFoundException("Local image missing")
                    }
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                }

                is AutoArtworkSource.EmbeddedAudioArt -> {
                    val cacheFile = getCacheFile(key)
                    if (!cacheFile.exists() || cacheFile.length() == 0L) {
                        val bytes = extractEmbeddedArt(source.audioFilePath)
                            ?: throw FileNotFoundException("No embedded art")
                        writeCacheFile(cacheFile, bytes)
                    }
                    ParcelFileDescriptor.open(cacheFile, ParcelFileDescriptor.MODE_READ_ONLY)
                }

                is AutoArtworkSource.ContentUriProxy -> {
                    val ctx = context ?: throw FileNotFoundException("No context")
                    val cacheFile = getCacheFile(key)
                    if (!cacheFile.exists() || cacheFile.length() == 0L) {
                        val targetUri = Uri.parse(source.uriString)
                        copyUriToCacheFile(ctx, targetUri, cacheFile)
                    }
                    ParcelFileDescriptor.open(cacheFile, ParcelFileDescriptor.MODE_READ_ONLY)
                }
            }
        } catch (e: FileNotFoundException) {
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to serve artwork for key=$key: ${t.message}")
            throw FileNotFoundException("Artwork unavailable")
        }
    }

    private fun getCacheDir(): File {
        val ctx = context ?: throw FileNotFoundException("No context")
        return File(ctx.cacheDir, CACHE_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }
    }

    private fun getCacheFile(key: String): File = File(getCacheDir(), "$key.img")

    private fun extractEmbeddedArt(audioFilePath: String): ByteArray? {
        val audioFile = File(audioFilePath)
        if (!audioFile.exists() || !audioFile.isFile) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(audioFilePath)
            retriever.embeddedPicture?.takeIf { it.isNotEmpty() && it.size <= MAX_COPY_BYTES }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun writeCacheFile(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(tmp).use { it.write(bytes) }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        pruneCacheIfNeeded(target.parentFile)
    }

    private fun copyUriToCacheFile(ctx: android.content.Context, uri: Uri, target: File) {
        val input = ctx.contentResolver.openInputStream(uri)
            ?: throw FileNotFoundException("Unable to open content URI")
        val tmp = File(target.parentFile, "${target.name}.tmp")
        var total = 0L
        input.use { stream ->
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_COPY_BYTES) {
                        tmp.delete()
                        throw FileNotFoundException("Artwork exceeds size limit")
                    }
                    out.write(buf, 0, read)
                }
            }
        }
        if (total == 0L) {
            tmp.delete()
            throw FileNotFoundException("Empty artwork stream")
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        pruneCacheIfNeeded(target.parentFile)
    }

    private fun pruneCacheIfNeeded(dir: File?) {
        val files = dir?.listFiles { f -> f.isFile && f.name.endsWith(".img") } ?: return
        if (files.size <= MAX_CACHED_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_CACHED_FILES)
            .forEach { runCatching { it.delete() } }
    }
}
