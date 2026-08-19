package com.mytvs.dashcam.model

import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

/** A recording on the SD card. */
data class Clip(
    val path: String,          // e.g. sd//norm/2025_04_18_172211_00.MP4
    val dir: String,           // norm | emr
    val name: String,          // 2025_04_18_172211_00.MP4
) {
    /** Full HTTP URL to download / stream this clip. */
    fun url(ip: String) = "http://$ip/$path"

    val locked: Boolean get() = dir == "emr"

    // Filename pattern: YYYY_MM_DD_HHMMSS_<cam>.MP4
    private val parts: List<String> get() = name.removeSuffix(".MP4").removeSuffix(".mp4").split("_")

    /** "2025-04-18" — used to group the list by day. Empty if unparseable. */
    val dateLabel: String get() = parts.takeIf { it.size >= 3 }?.let { "${it[0]}-${it[1]}-${it[2]}" } ?: "Unknown date"

    /** "17:16:20" */
    val timeLabel: String get() = parts.getOrNull(3)?.takeIf { it.length == 6 }
        ?.let { "${it.substring(0, 2)}:${it.substring(2, 4)}:${it.substring(4, 6)}" } ?: name

    /** Start time in epoch millis (camera local time), from the filename. 0 if unparseable. */
    val startMillis: Long by lazy {
        val p = parts
        if (p.size < 4) 0L else runCatching {
            SimpleDateFormat("yyyy_MM_dd_HHmmss", Locale.US)
                .parse("${p[0]}_${p[1]}_${p[2]}_${p[3]}")!!.time
        }.getOrDefault(0L)
    }
}

/**
 * One continuous recording, as the camera actually stored it: a run of back-to-back segments.
 *
 * The firmware always closes a file at 60 s and opens the next one — there is no parameter to
 * change that (every candidate `-type=` returns -2222), so a 15-minute drive lands on the card as
 * 15 files. Grouping them back together is what makes "one video" possible.
 *
 * [clips] is ordered oldest-first, which is the order they must be played or joined in.
 */
data class Session(val clips: List<Clip>) {
    val first: Clip get() = clips.first()
    val last: Clip get() = clips.last()
    val locked: Boolean get() = first.locked
    val dateLabel: String get() = first.dateLabel
    val startLabel: String get() = first.timeLabel

    /** Approximate: the final segment's own length isn't known without a per-file query. */
    val approxMinutes: Int get() =
        (((last.startMillis - first.startMillis) / 60_000L).toInt() + 1).coerceAtLeast(1)

    val mergedName: String get() =
        first.name.removeSuffix(".MP4").removeSuffix(".mp4") + "_merged_${clips.size}clips.MP4"
}

/** Segments are 60 s apart while recording runs; a longer gap means the camera was stopped. */
private const val SESSION_GAP_MS = 75_000L

/** Rebuilds continuous recordings from the flat segment list. Newest session first. */
fun List<Clip>.toSessions(): List<Session> {
    val sessions = mutableListOf<Session>()
    var run = mutableListOf<Clip>()
    for (clip in filter { it.startMillis > 0 }.sortedBy { it.startMillis }) {
        if (run.isEmpty() || clip.startMillis - run.last().startMillis <= SESSION_GAP_MS) {
            run.add(clip)
        } else {
            sessions.add(Session(run))
            run = mutableListOf(clip)
        }
    }
    if (run.isNotEmpty()) sessions.add(Session(run))
    // Clips with unparseable names can't be ordered, so each stands alone.
    filter { it.startMillis == 0L }.forEach { sessions.add(Session(listOf(it))) }
    return sessions.sortedByDescending { it.first.startMillis }
}

/** A selectable option: [label] shown to the user, [send] is the raw value the CGI accepts. */
data class SettingOption(val label: String, val send: String)

/**
 * One device setting. [options] empty = read-only display.
 * [selected] is the *send* value currently active (so chips compare against it, not the label).
 *
 * Why the split: some params (e.g. AUDIO) advertise capability "OFF,ON" but the value is "1"/"0"
 * and the CGI only accepts "0"/"1" — sending "ON" returns -2222. So we map label->send.
 */
data class Setting(
    val type: String,
    val label: String,
    val description: String,
    val group: String,
    val rawValue: String,
    val options: List<SettingOption> = emptyList(),
    val selected: String = rawValue,
)

/** Snapshot of device status for the dashboard. */
data class CameraStatus(
    val model: String = "",
    val firmware: String = "",
    val product: String = "",
    val rtc: String = "",
    val recording: Boolean = false,
    val emrRecording: Boolean = false,
    val workmode: String = "",
    val sdMounted: Boolean = false,
    val sdFreeMb: Long = 0,
    val sdTotalMb: Long = 0,
    val ssid: String = "",
    val channel: String = "1",
) {
    val sdUsedFraction: Float
        get() = if (sdTotalMb <= 0) 0f else ((sdTotalMb - sdFreeMb).toFloat() / sdTotalMb).coerceIn(0f, 1f)

    /** How far the camera's clock is from the phone's, in seconds. Null when it isn't readable. */
    val clockDriftSeconds: Long?
        get() = runCatching {
            val t = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(rtc)!!.time
            TimeUnit.MILLISECONDS.toSeconds(kotlin.math.abs(System.currentTimeMillis() - t))
        }.getOrNull()
}

/** Live Wi-Fi quality, shown so a stalling stream has an obvious explanation. */
data class LinkQuality(
    val ssid: String = "",
    val rssi: Int = 0,
    val linkSpeedMbps: Int = 0,
) {
    /** 0..4 bars from RSSI, matching the thresholds Android uses for its own indicator. */
    val bars: Int get() = when {
        rssi == 0 -> 0
        rssi >= -55 -> 4
        rssi >= -66 -> 3
        rssi >= -77 -> 2
        else -> 1
    }
    val label: String get() = when (bars) {
        4 -> "Excellent"; 3 -> "Good"; 2 -> "Fair"; 1 -> "Weak"; else -> "Unknown"
    }
}

/** One line of the self-test on the Status tab. */
data class Check(val name: String, val ok: Boolean, val detail: String)

/** A video saved on the phone — downloaded segment or a merged recording. */
data class LocalVideo(
    val file: File,
    val sizeBytes: Long,
    val durationMs: Long,
    val merged: Boolean,
) {
    val name: String get() = file.name
    val sizeLabel: String get() = sizeBytes.asFileSize()
    val durationLabel: String get() = durationMs.asDuration()
}

/** Progress of the one long-running transfer the app allows at a time. */
data class Transfer(
    val title: String,
    val detail: String,
    val percent: Int,
    val cancellable: Boolean = true,
)

/** How the camera connection currently stands. Drives the banner at the top of the app. */
enum class ConnState { Idle, Connecting, Connected, Reconnecting, Failed }

enum class ThemeMode { System, Dark, Light }

/**
 * One-shot messages for the snackbar, each able to carry the one action worth offering next —
 * "Retry" after a failure, "Play" once a video has finished saving.
 */
sealed interface UiEvent {
    data class Info(
        val message: String,
        val actionLabel: String? = null,
        val action: (() -> Unit)? = null,
    ) : UiEvent

    data class Failure(val message: String, val retry: (() -> Unit)? = null) : UiEvent
}

fun Long.asFileSize(): String = when {
    this >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f GB", this / 1024.0 / 1024 / 1024)
    this >= 1024L * 1024 -> "${this / 1024 / 1024} MB"
    this >= 1024 -> "${this / 1024} KB"
    else -> "$this B"
}

fun Long.asDuration(): String {
    val total = this / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}
