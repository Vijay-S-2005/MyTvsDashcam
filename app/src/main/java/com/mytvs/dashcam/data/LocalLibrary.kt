package com.mytvs.dashcam.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.mytvs.dashcam.model.LocalVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Everything the app has saved to the phone: downloaded segments and merged recordings.
 *
 * Files live in the app's own external Movies folder, which needs no storage permission. That also
 * hides them from the gallery, so [exportToGallery] exists for the moment someone wants to keep a
 * clip for real or hand it to an insurer.
 */
class LocalLibrary(context: Context) {

    private val app = context.applicationContext

    fun dir(): File =
        File(app.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "dashcam").apply { mkdirs() }

    fun freeBytes(): Long = dir().usableSpace

    suspend fun list(): List<LocalVideo> = withContext(Dispatchers.IO) {
        dir().listFiles { f -> f.isFile && f.name.endsWith(".MP4", true) }
            .orEmpty()
            .sortedByDescending { it.lastModified() }
            .map { LocalVideo(it, it.length(), durationOf(it), merged = it.name.contains("_merged_")) }
    }

    suspend fun totalBytes(): Long = withContext(Dispatchers.IO) {
        dir().listFiles()?.sumOf { it.length() } ?: 0L
    }

    private fun durationOf(file: File): Long {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { mmr.release() }
        }
    }

    fun delete(video: LocalVideo): Boolean = video.file.delete()

    private fun uriFor(file: File): Uri =
        FileProvider.getUriForFile(app, "${app.packageName}.files", file)

    fun shareIntent(video: LocalVideo): Intent = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, uriFor(video.file))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }.let { Intent.createChooser(it, "Share ${video.name}") }

    fun openIntent(video: LocalVideo): Intent = openIntent(video.file)

    /** Hands the file to whichever video player the phone prefers. */
    fun openIntent(file: File): Intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uriFor(file), "video/mp4")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Starts playback in an external player. Returns false when the phone has none installed. */
    fun playExternally(file: File): Boolean =
        runCatching { app.startActivity(openIntent(file)) }.isSuccess

    /**
     * Copies a video into the shared Movies collection so it shows up in the gallery.
     *
     * Android 10 raised the wall around shared storage, so this writes through MediaStore there and
     * falls back to a plain file copy plus a media scan on older versions.
     */
    suspend fun exportToGallery(video: LocalVideo): String = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, video.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$GALLERY_FOLDER")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = app.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("the gallery refused a new entry")
            resolver.openOutputStream(uri).use { out ->
                requireNotNull(out) { "couldn't open the gallery entry for writing" }
                video.file.inputStream().use { it.copyTo(out) }
            }
            resolver.update(uri, ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }, null, null)
        } else {
            @Suppress("DEPRECATION")
            val target = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                GALLERY_FOLDER
            ).apply { mkdirs() }
            val out = File(target, video.name)
            video.file.copyTo(out, overwrite = true)
            MediaScannerConnection.scanFile(app, arrayOf(out.absolutePath), arrayOf("video/mp4"), null)
        }
        "Movies/$GALLERY_FOLDER"
    }

    private companion object {
        const val GALLERY_FOLDER = "myTVS Dashcam"
    }
}
