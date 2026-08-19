package com.mytvs.dashcam.net

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/**
 * Joins the camera's 60-second segments back into a single MP4.
 *
 * Every segment comes off the same encoder with the same codec, resolution and frame rate, so the
 * compressed samples are copied straight through to a new container — no re-encode, no quality
 * loss, and fast enough to run on the phone.
 *
 * Each segment's timestamps restart near zero, so they're rebased onto a running offset. Video and
 * audio advance by the same amount per segment to keep the two tracks in sync across the joins.
 */
object ClipMerger {

    private const val MIN_BUFFER = 2 * 1024 * 1024

    /** Merges [parts] (oldest first) into [dest]. [onPart] reports the index being written. */
    suspend fun merge(parts: List<File>, dest: File, onPart: (Int) -> Unit = {}): File =
        withContext(Dispatchers.IO) {
            require(parts.isNotEmpty()) { "no segments to merge" }

            val muxer = MediaMuxer(dest.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var videoOut = -1
            var audioOut = -1
            var bufferSize = MIN_BUFFER

            // Track layout is taken from the first segment; the rest are identical by construction.
            val probe = MediaExtractor()
            try {
                probe.setDataSource(parts.first().absolutePath)
                for (i in 0 until probe.trackCount) {
                    val format = probe.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    bufferSize = maxOf(bufferSize, format.intOrNull(MediaFormat.KEY_MAX_INPUT_SIZE) ?: 0)
                    when {
                        mime.startsWith("video/") && videoOut < 0 -> {
                            videoOut = muxer.addTrack(format)
                            format.intOrNull(MediaFormat.KEY_ROTATION)?.let { muxer.setOrientationHint(it) }
                        }
                        mime.startsWith("audio/") && audioOut < 0 -> audioOut = muxer.addTrack(format)
                    }
                }
            } finally {
                probe.release()
            }
            check(videoOut >= 0) { "first segment has no video track" }

            val buffer = ByteBuffer.allocate(bufferSize)
            val info = MediaCodec.BufferInfo()
            var offsetUs = 0L

            muxer.start()
            try {
                parts.forEachIndexed { index, file ->
                    onPart(index)
                    val extractor = MediaExtractor()
                    try {
                        extractor.setDataSource(file.absolutePath)

                        val outTrack = HashMap<Int, Int>()
                        var declaredUs = 0L
                        for (i in 0 until extractor.trackCount) {
                            val format = extractor.getTrackFormat(i)
                            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                            declaredUs = maxOf(declaredUs, format.longOrNull(MediaFormat.KEY_DURATION) ?: 0L)
                            val out = when {
                                mime.startsWith("video/") -> videoOut
                                mime.startsWith("audio/") -> audioOut
                                else -> -1
                            }
                            if (out >= 0) {
                                outTrack[i] = out
                                extractor.selectTrack(i)
                            }
                        }

                        val firstPts = HashMap<Int, Long>()
                        var lastPts = 0L
                        while (true) {
                            val track = extractor.sampleTrackIndex
                            if (track < 0) break
                            val out = outTrack[track]
                            val size = extractor.readSampleData(buffer, 0)
                            if (out == null || size <= 0) {
                                extractor.advance()
                                continue
                            }
                            val rebased = (extractor.sampleTime -
                                firstPts.getOrPut(track) { extractor.sampleTime.coerceAtLeast(0) })
                                .coerceAtLeast(0)
                            info.offset = 0
                            info.size = size
                            info.presentationTimeUs = offsetUs + rebased
                            info.flags = extractor.sampleFlags
                            muxer.writeSampleData(out, buffer, info)
                            lastPts = maxOf(lastPts, rebased)
                            extractor.advance()
                        }
                        offsetUs += maxOf(declaredUs, lastPts)
                    } finally {
                        extractor.release()
                    }
                }
            } finally {
                runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
            dest
        }

    // MediaFormat.containsKey() needs API 29; minSdk here is 24, and a missing key throws.
    private fun MediaFormat.intOrNull(key: String): Int? = runCatching { getInteger(key) }.getOrNull()
    private fun MediaFormat.longOrNull(key: String): Long? = runCatching { getLong(key) }.getOrNull()
}
