package com.landrop.app.core

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Temporary copies used only when a picked content URI cannot be read in one
 * consistent pass. The copy's real length is what gets sent, so a provider that
 * declares more than it serves (Huawei gallery does this for motion photos) still
 * transfers what could be read. Copies that do not even start like a picture are
 * rejected rather than reported as a successful transfer.
 *
 * Files live in cacheDir, are deleted as soon as the transfer ends, are swept
 * on startup, and are age/size pruned while the service is running.
 */
object SendCache {

    private const val DIR_NAME = "LanDrop-send"
    private const val MAX_AGE_MS = 60L * 60 * 1000
    private const val MAX_BYTES = 1024L * 1024 * 1024
    private const val RESERVE_BYTES = 32L * 1024 * 1024

    private val active = ConcurrentHashMap.newKeySet<String>()

    private fun dir(context: Context): File = File(context.cacheDir, DIR_NAME)

    /** A staged copy plus the largest byte count any source produced (for errors). */
    data class CopyResult(val file: File?, val bestBytes: Long)

    /**
     * Copies a picked URI to the cache using several read paths, because gallery
     * providers disagree about what a "live"/motion photo URI exposes: some
     * return the still only, some transcode it, and some report a size that
     * includes a video they never serve.
     *
     * Copies are ranked: matching the picker's declared size or a motion photo
     * with its video wins outright; an intact picture (trailing vendor data is
     * fine) beats a readable fragment; anything that does not start like a
     * picture is rejected. [preferMotion] keeps looking for the full
     * still-plus-video copy instead of taking the size shortcut.
     */
    suspend fun prepareVerified(
        context: Context,
        uri: Uri,
        name: String,
        mime: String?,
        expectedSize: Long,
        preferMotion: Boolean = false
    ): CopyResult {
        val original = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            mediaStoreUri(context, uri)
        } else {
            null
        }
        val image = MotionPhotos.looksLikeImage(name, mime)
        val rejected = ArrayList<File>()
        var best: File? = null
        var bestRank = 0
        var bestBytes = 0L

        // Higher rank wins; equal rank keeps the larger copy.
        fun consider(copy: File, rank: Int) {
            if (rank > bestRank || (rank == bestRank && copy.length() > (best?.length() ?: -1L))) {
                release(best)
                best = copy
                bestRank = rank
            } else {
                rejected += copy
            }
        }

        try {
            val openers = ArrayList<() -> InputStream?>()
            if (original != null) {
                openers += { context.contentResolver.openInputStream(original) }
            }
            if (image) {
                openers += {
                    context.contentResolver
                        .openTypedAssetFileDescriptor(uri, "*/*", null)
                        ?.createInputStream()
                }
            }
            openers += { context.contentResolver.openInputStream(uri) }

            for (open in openers) {
                val copy = copyFrom(context, name, expectedSize, open) ?: continue
                val size = copy.length()
                if (size > bestBytes) bestBytes = size

                if (size == expectedSize && !preferMotion) {
                    release(best)
                    return CopyResult(copy, bestBytes)
                }
                if (MotionPhotos.isComplete(copy)) {
                    release(best)
                    return CopyResult(copy, bestBytes)
                }
                val rank = when {
                    !image -> 0
                    MotionPhotos.isCompleteImage(copy) -> 2
                    MotionPhotos.hasImageHeader(copy) -> 1
                    else -> 0
                }
                if (rank == 0) rejected += copy else consider(copy, rank)
            }
            return CopyResult(best, bestBytes)
        } catch (e: Throwable) {
            release(best)
            throw e
        } finally {
            rejected.forEach { release(it) }
        }
    }

    private suspend fun copyFrom(
        context: Context,
        name: String,
        expectedSize: Long,
        open: () -> InputStream?
    ): File? {
        val root = dir(context).apply { mkdirs() }
        if (!root.isDirectory) return null

        val needed = (if (expectedSize > 0L) expectedSize else 0L) + RESERVE_BYTES
        if (root.usableSpace in 1 until needed) return null

        val target = File(root, "${UUID.randomUUID()}-${Files.safeFileName(name)}")
        var total = 0L
        try {
            val input = open() ?: return null
            input.use { source ->
                target.outputStream().buffered(64 * 1024).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = source.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        total += read
                    }
                }
            }
            if (total <= 0L) {
                target.delete()
                return null
            }
            active.add(target.absolutePath)
            return target
        } catch (e: CancellationException) {
            target.delete()
            throw e
        } catch (_: Exception) {
            target.delete()
            return null
        }
    }

    /** Raw MediaStore item behind a documents URI, when there is one. */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun mediaStoreUri(context: Context, uri: Uri): Uri? {
        val media = runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull()
            ?: return null
        if (media == uri) return null
        return runCatching { MediaStore.setRequireOriginal(media) }.getOrDefault(media)
    }

    fun release(file: File?) {
        if (file == null) return
        active.remove(file.absolutePath)
        runCatching { file.delete() }
    }

    /** Called once at process start: nothing can be active yet. */
    fun sweepStartup(context: Context) {
        active.clear()
        runCatching { dir(context).listFiles()?.forEach { it.delete() } }
    }

    /** Age and size pruning; active files are never touched. */
    fun sweepPeriodic(context: Context) {
        val root = dir(context)
        val now = System.currentTimeMillis()
        val files = runCatching { root.listFiles()?.filter { it.isFile } ?: emptyList() }
            .getOrDefault(emptyList())

        for (file in files) {
            if (file.absolutePath in active) continue
            if (now - file.lastModified() > MAX_AGE_MS) file.delete()
        }

        val remaining = runCatching { root.listFiles()?.filter { it.isFile } ?: emptyList() }
            .getOrDefault(emptyList())
        var total = remaining.sumOf { it.length() }
        if (total <= MAX_BYTES) return

        remaining.sortedBy { it.lastModified() }.forEach { file ->
            if (total <= MAX_BYTES) return@forEach
            if (file.absolutePath in active) return@forEach
            val size = file.length()
            if (file.delete()) total -= size
        }
    }
}