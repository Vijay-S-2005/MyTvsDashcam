package com.mytvs.dashcam.net

import com.mytvs.dashcam.model.CameraStatus
import com.mytvs.dashcam.model.Check
import com.mytvs.dashcam.model.Clip
import com.mytvs.dashcam.model.Setting
import com.mytvs.dashcam.model.SettingOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * Talks to the Goke/Hisilicon dashcam over its thttpd CGI on :80.
 *
 * Two hard-won rules baked in (these are why the stock app fails on this unit):
 *   1. Camera IP is dynamic (DHCP gateway), not hardcoded.  -> [ip] is injected.
 *   2. NO leading '&' after '?'. The firmware rejects `?&-dir=` with -2222.
 *      Every query here is built clean: `?-dir=norm&-start=0`.
 *
 * The AP is a 2.4 GHz link on a device that is also writing video, so single requests drop under
 * load. Every call gets one quiet retry before it becomes an error the user has to read.
 *
 * Scope = ONLY endpoints verified live on this unit. No photo/GPS/Novatek/Yizhi.
 */
class CameraClient(@Volatile var ip: String = "192.168.0.1") {

    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val base get() = "http://$ip/cgi-bin/hisnet"

    // ---- transport --------------------------------------------------------

    private suspend fun get(url: String, attempts: Int = 2): String = withContext(Dispatchers.IO) {
        var last: CamError = CamError.Unreachable(ip)
        repeat(attempts) { attempt ->
            try {
                http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (!r.isSuccessful) throw CamError.Http(r.code)
                    return@withContext r.body?.string().orEmpty()
                }
            } catch (e: SocketTimeoutException) {
                last = CamError.Timeout()
            } catch (e: CamError) {
                if (!e.retryable) throw e
                last = e
            } catch (e: IOException) {
                last = CamError.Unreachable(ip)
            }
            if (attempt < attempts - 1) delay(300L * (attempt + 1))
        }
        throw last
    }

    /** GET a hisnet CGI. [query] must NOT start with '&'. */
    private suspend fun cgi(name: String, query: String = "", attempts: Int = 2): String {
        val q = if (query.isBlank()) "?" else "?$query"
        return get("$base/$name.cgi$q", attempts)
    }

    /** Runs a CGI that has no useful body, mapping a firmware code to a readable failure. */
    private suspend fun command(name: String, query: String, what: String): Boolean {
        val body = cgi(name, query)
        when (val code = cgiErrorCode(body)) {
            null -> return true
            -2222 -> throw CamError.Rejected(what)
            else -> throw CamError.Firmware(code)
        }
    }

    /** For status pieces that are nice-to-have: a miss leaves the field blank instead of failing. */
    private suspend fun optional(name: String, query: String = ""): String =
        runCatching { cgi(name, query, attempts = 1) }.getOrDefault("")

    // ---- status ---------------------------------------------------------

    suspend fun status(wifiSsid: String): CameraStatus {
        // Work state doubles as the liveness probe: if this fails, we're not talking to the camera.
        val ws = CgiParse.vars(cgi("getworkstate"))
        val attr = CgiParse.vars(optional("getdeviceattr"))
        val sd = CgiParse.vars(optional("getsdstatus"))
        val wifi = CgiParse.vars(optional("getwifi"))
        val chnl = CgiParse.vars(optional("getcamchnl", "-camid=0"))
        return CameraStatus(
            model = attr["model"] ?: "",
            firmware = attr["softversion"] ?: "",
            product = attr["product"] ?: "",
            rtc = attr["rtc"] ?: "",
            recording = (ws["running"] ?: "false").equals("true", true),
            emrRecording = (ws["emrrecord"] ?: "false").equals("true", true),
            workmode = ws["workmode"] ?: "",
            sdMounted = (sd["sdstatus"] ?: "0") == "1",
            sdFreeMb = (sd["sdfreespace"] ?: "0").toLongOrNull() ?: 0,
            sdTotalMb = (sd["sdtotalspace"] ?: "0").toLongOrNull() ?: 0,
            ssid = wifi["wifissid"] ?: wifiSsid,
            channel = chnl["camchnl"] ?: "1",
        )
    }

    suspend fun rtspUrl(): String {
        val ch = CgiParse.vars(optional("getcamchnl", "-camid=0"))["camchnl"] ?: "1"
        return "rtsp://$ip/livestream/$ch"
    }

    // ---- recording / events --------------------------------------------

    suspend fun stopRecording() = command("workmodecmd", "-cmd=stop", "the stop command")
    suspend fun startRecording() = command("workmodecmd", "-cmd=start", "the start command")
    suspend fun emergencyLock() = command("workmodecmd", "-cmd=emrbegin", "emergency recording")

    suspend fun isRecording(): Boolean =
        (CgiParse.vars(cgi("getworkstate"))["running"] ?: "false").equals("true", true)

    /**
     * Restarts recording and confirms it really restarted.
     *
     * `workmodecmd -cmd=start` answers "Success" even when the firmware quietly ignores it, leaving
     * a dashcam that isn't recording — the one failure that matters. So the work state is checked
     * rather than believed, with a second attempt before giving up.
     */
    suspend fun resumeRecording(): Boolean {
        repeat(2) { attempt ->
            runCatching { startRecording() }
            delay(if (attempt == 0) 900 else 2_500)
            if (runCatching { isRecording() }.getOrDefault(false)) return true
        }
        return false
    }

    // ---- files ----------------------------------------------------------

    /**
     * List clips in a dir ("norm" or "emr"). REQUIRES recording already stopped — the firmware
     * answers -2222 while it is running, which surfaces as [CamError.Busy]. Callers stop once
     * around a whole browsing session; a stop+start per list churns out a junk clip each time
     * (verified: every start->stop adds one file).
     */
    suspend fun listClips(dir: String): List<Clip> {
        val body = cgi("getdirfilelist", "-dir=$dir&-start=0&-end=500")
        when (val code = cgiErrorCode(body)) {
            null -> Unit
            -2222 -> throw CamError.Busy()
            else -> throw CamError.Firmware(code)
        }
        return body.split(";")
            .map { it.trim() }
            .filter { it.endsWith(".MP4", true) }
            .map { Clip(path = it, dir = dir, name = it.substringAfterLast('/')) }
    }

    /** size in bytes and duration in ms, straight from the firmware. Nulls when it won't say. */
    suspend fun fileInfo(clip: Clip): Pair<Long?, Long?> {
        val vars = CgiParse.vars(optional("getfileinfo", "-name=${clip.path}"))
        return vars["size"]?.toLongOrNull() to vars["time"]?.toLongOrNull()
    }

    /**
     * Total bytes for [clips], falling back to a typical segment size when the camera won't say.
     *
     * Asked in parallel: one round trip per segment, run sequentially, added seconds of dead time
     * before a download even started.
     */
    suspend fun totalBytes(clips: List<Clip>): Long = coroutineScope {
        val gate = Semaphore(META_PARALLELISM)
        clips.map { clip ->
            async { gate.withPermit { fileInfo(clip).first ?: TYPICAL_SEGMENT_BYTES } }
        }.awaitAll().sum()
    }

    /** Stream URL for progressive HTTP playback of a recording in ExoPlayer. */
    fun clipUrl(clip: Clip) = clip.url(ip)

    /**
     * Download a clip to [dest]. Returns bytes written.
     *
     * Buffers are deliberately large: at 256 KB the copy loop stops being the bottleneck and the
     * 2.4 GHz link is, which is where the ceiling belongs.
     */
    suspend fun download(clip: Clip, dest: File, onProgress: (Long, Long) -> Unit = { _, _ -> }): Long =
        withContext(Dispatchers.IO) {
            http.newCall(Request.Builder().url(clip.url(ip)).build()).execute().use { r ->
                if (!r.isSuccessful) throw CamError.Http(r.code)
                val body = r.body ?: throw CamError.Unreachable(ip)
                val total = body.contentLength()
                var written = 0L
                body.byteStream().buffered(DOWNLOAD_BUFFER).use { input ->
                    dest.outputStream().buffered(DOWNLOAD_BUFFER).use { out ->
                        val buf = ByteArray(DOWNLOAD_BUFFER)
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            out.write(buf, 0, n); written += n
                            onProgress(written, total)
                        }
                    }
                }
                written
            }
        }

    /**
     * destructive.
     *
     * `deletefile.cgi` is real and `-name` is the only argument it accepts (everything else answers
     * `-5555`), but it replies `-2222` for every kind of "didn't happen" — busy, locked, and even a
     * filename that was never on the card. So the reply is not trusted: the card is re-listed and
     * the file's absence is what counts as success.
     *
     * Deliberately does *not* stop recording first: verified against this firmware, a delete during
     * an active recording succeeds and recording carries on. Stopping would only add a stop/start
     * cycle, and that churn is what eventually wedges the camera.
     */
    suspend fun delete(clip: Clip): Boolean {
        if (cgiErrorCode(cgi("deletefile", "-name=${clip.path}")) == null) return true
        // One retry: it also refuses for the second or two spent closing a file it just wrote.
        delay(700)
        if (cgiErrorCode(cgi("deletefile", "-name=${clip.path}")) == null) return true
        if (!exists(clip)) return true
        throw CamError.DeleteRefused()
    }

    /**
     * True while the card still holds this clip.
     *
     * `getfileinfo` is the right question to ask: it returns real values for a file that exists and
     * `-2222` for one that doesn't, and unlike a directory listing it answers while recording.
     */
    private suspend fun exists(clip: Clip): Boolean =
        CgiParse.vars(cgi("getfileinfo", "-name=${clip.path}"))["size"] != null

    // ---- settings -------------------------------------------------------

    private data class Param(
        val type: String, val label: String, val group: String, val desc: String,
        val readOnly: Boolean = false,   // firmware rejects setcommparam for this one
    )

    /**
     * Settings confirmed present AND settable on this unit (verified live), safety-first.
     * Excluded: SCREEN_BRIGHTNESS (set scrambles the value), LOW_POWER_PROTECT (per request).
     * LANGUAGE is read-only (set rejects every value) so it's display-only.
     */
    private val commonTypes = listOf(
        Param("GSR_SENSITIVITY", "G-sensor sensitivity", "Incident detection",
            "Auto-locks the current clip on a sudden jolt — a collision or hard brake — so it survives the loop-overwrite. Higher triggers on smaller bumps; OFF means manual lock only."),
        Param("GSR_PARKING", "Parking monitor", "Incident detection",
            "While the car is parked (needs constant power, e.g. a hardwire kit), an impact wakes the camera to record and lock a short clip. Higher is more sensitive; OFF disables it."),
        Param("AUDIO", "Microphone", "Recording",
            "Record in-car and road audio along with the video. Off = silent video."),
        Param("LOW_FPS_REC", "Low-FPS recording", "Recording",
            "Records fewer frames per second (time-lapse style) to fit much more footage on the card."),
        Param("VOLUME", "Speaker volume", "Camera",
            "Loudness of the camera's beeps and voice prompts."),
        Param("BOOTSOUND", "Boot sound", "Camera",
            "Play a chime when the camera powers on."),
        Param("LANGUAGE", "Language", "Camera",
            "Camera menu / voice language (read-only on this firmware).", readOnly = true),
    )

    suspend fun readSettings(): List<Setting> = commonTypes.mapNotNull { p ->
        val v = optional("getcommparam", "-type=${p.type}")
        val value = CgiParse.vars(v)["value"] ?: return@mapNotNull null
        if (p.readOnly) return@mapNotNull Setting(p.type, p.label, p.desc, p.group, value)

        val capBody = optional("getcommparamcapability", "-type=${p.type}")
        val cap = CgiParse.vars(capBody)["capability"]
            ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

        // Boolean params report value as "0"/"1" (and may label caps "OFF,ON"); the CGI only
        // accepts "0"/"1". Map them to Off/On chips that send "0"/"1".
        val isBool = value in listOf("0", "1") ||
            cap.map { it.uppercase() }.sorted() == listOf("OFF", "ON")
        when {
            isBool -> {
                val on = value == "1" || value.equals("ON", true)
                Setting(p.type, p.label, p.desc, p.group, value,
                    options = listOf(SettingOption("Off", "0"), SettingOption("On", "1")),
                    selected = if (on) "1" else "0")
            }
            cap.isNotEmpty() ->
                Setting(p.type, p.label, p.desc, p.group, value,
                    options = cap.map { SettingOption(it, it) }, selected = value)
            else ->
                Setting(p.type, p.label, p.desc, p.group, value, options = emptyList(), selected = value)
        }
    }

    suspend fun setSetting(type: String, value: String) =
        command("setcommparam", "-type=$type&-value=$value", "$type = $value")

    // ---- system ---------------------------------------------------------

    /** time = "YYYYMMDDHHmmss" */
    suspend fun setTime(time: String) = command("setsystime", "-time=$time", "the clock update")

    /**
     * destructive — wipes the SD. Mirrors the app: stop recording, try -format&-partition=1,
     * fall back to plain -format, success = sdstatus="1". (CGIs fail while recording.)
     */
    suspend fun formatSd(): Boolean {
        val wasRec = isRecording()
        if (wasRec) stopRecording()
        return try {
            val r1 = cgi("sdcommand", "-format&-partition=1")
            if (CgiParse.vars(r1)["sdstatus"] == "1") return true
            val r2 = cgi("sdcommand", "-format")
            if (CgiParse.vars(r2)["sdstatus"] == "1") true
            else throw CamError.Rejected("the format request")
        } finally {
            if (wasRec) runCatching { startRecording() }
        }
    }

    suspend fun factoryReset(): Boolean {
        val wasRec = isRecording()
        if (wasRec) stopRecording()
        return try {
            command("reset", "", "the factory reset")
        } finally {
            if (wasRec) runCatching { startRecording() }
        }
    }

    // ---- diagnostics ----------------------------------------------------

    /**
     * Walks the endpoints the app depends on and reports which answer. Turns "it doesn't work"
     * into something specific, without the user needing a laptop and curl.
     */
    suspend fun diagnose(): List<Check> {
        val checks = mutableListOf<Check>()

        suspend fun probe(name: String, detailOnOk: suspend () -> String) {
            checks += runCatching { Check(name, true, detailOnOk()) }
                .getOrElse { Check(name, false, (it as? CamError)?.message ?: it.message.orEmpty()) }
        }

        probe("Camera reachable at $ip") {
            val attr = CgiParse.vars(cgi("getdeviceattr"))
            attr["model"]?.takeIf { it.isNotBlank() } ?: "responded"
        }
        probe("Recording engine") {
            val ws = CgiParse.vars(cgi("getworkstate"))
            "${ws["workmode"]}, running=${ws["running"]}"
        }
        probe("SD card") {
            val sd = CgiParse.vars(cgi("getsdstatus"))
            if (sd["sdstatus"] != "1") throw CamError.NoSdCard()
            "${sd["sdfreespace"]} MB free of ${sd["sdtotalspace"]} MB"
        }
        probe("Wi-Fi module") {
            val w = CgiParse.vars(cgi("getwifi"))
            "${w["wifissid"]} on channel ${w["wifichannel"]}"
        }
        probe("Live stream channel") {
            val c = CgiParse.vars(cgi("getcamchnl", "-camid=0"))
            "rtsp://$ip/livestream/${c["camchnl"]}"
        }
        probe("Settings readable") {
            val v = CgiParse.vars(cgi("getcommparam", "-type=AUDIO"))["value"]
                ?: throw CamError.Unsupported("settings reads")
            "microphone = $v"
        }
        probe("File index") {
            if (isRecording()) throw CamError.Busy()
            "${listClips("norm").size} normal, ${listClips("emr").size} locked"
        }
        return checks
    }

    private companion object {
        /** Observed segment sizes run 20-84 MB; used only to pre-check free space. */
        const val TYPICAL_SEGMENT_BYTES = 70L * 1024 * 1024
        const val DOWNLOAD_BUFFER = 256 * 1024
        const val META_PARALLELISM = 4
    }
}
