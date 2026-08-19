package com.mytvs.dashcam.net

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Client-side video thumbnails. The camera has no thumbnail endpoint, so we pull the first
 * frame straight from the HTTP MP4 with MediaMetadataRetriever. It only reads the moov atom +
 * the opening frames, not the whole 40 MB file. Bitmaps are cached in memory.
 *
 * Requests ride the same Wi-Fi binding as everything else (bindProcessToNetwork), so they
 * reach the camera even with mobile data on. Local files saved on the phone go through the same
 * cache, just with a path instead of a URL.
 */
object Thumbs {
    private val cache = LruCache<String, Bitmap>(64)

    suspend fun get(source: String): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(source)?.let { return@withContext it }
        val mmr = MediaMetadataRetriever()
        try {
            if (source.startsWith("http", ignoreCase = true)) {
                mmr.setDataSource(source, HashMap())
            } else {
                mmr.setDataSource(source)
            }
            val frame = mmr.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@withContext null
            val scaled = scale(frame, 320)
            if (scaled != frame) frame.recycle()
            cache.put(source, scaled)
            scaled
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun scale(src: Bitmap, targetW: Int): Bitmap {
        if (src.width <= targetW) return src
        val h = (src.height.toFloat() / src.width * targetW).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, targetW, h, true)
    }
}
