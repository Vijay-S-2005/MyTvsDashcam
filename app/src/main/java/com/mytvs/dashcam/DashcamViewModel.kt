package com.mytvs.dashcam

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mytvs.dashcam.data.LocalLibrary
import com.mytvs.dashcam.data.Prefs
import com.mytvs.dashcam.model.CameraStatus
import com.mytvs.dashcam.model.Check
import com.mytvs.dashcam.model.Clip
import com.mytvs.dashcam.model.ConnState
import com.mytvs.dashcam.model.LinkQuality
import com.mytvs.dashcam.model.LocalVideo
import com.mytvs.dashcam.model.Session
import com.mytvs.dashcam.model.Setting
import com.mytvs.dashcam.model.ThemeMode
import com.mytvs.dashcam.model.Transfer
import com.mytvs.dashcam.model.UiEvent
import com.mytvs.dashcam.model.asFileSize
import com.mytvs.dashcam.net.CamError
import com.mytvs.dashcam.net.CameraClient
import com.mytvs.dashcam.net.ClipMerger
import com.mytvs.dashcam.net.WifiBinder
import com.mytvs.dashcam.net.userText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class UiState(
    val conn: ConnState = ConnState.Idle,
    val connError: String? = null,
    val status: CameraStatus = CameraStatus(),
    val link: LinkQuality = LinkQuality(),
    val rtspUrl: String = "",
    val normClips: List<Clip> = emptyList(),
    val emrClips: List<Clip> = emptyList(),
    val settings: List<Setting> = emptyList(),
    val loadingFiles: Boolean = false,
    val loadingSettings: Boolean = false,
    val transfer: Transfer? = null,
    val library: List<LocalVideo> = emptyList(),
    val libraryBytes: Long = 0,
    val checks: List<Check> = emptyList(),
    val checking: Boolean = false,
    val theme: ThemeMode = ThemeMode.Dark,
    val autoConnect: Boolean = true,
    val autoSyncTime: Boolean = true,
    val keepScreenOn: Boolean = true,
    val joinDownloads: Boolean = true,
) {
    val connected: Boolean get() = conn == ConnState.Connected || conn == ConnState.Reconnecting
    val busy: Boolean get() = transfer != null
}

class DashcamViewModel(app: Application) : AndroidViewModel(app) {

    private val binder = WifiBinder(app)
    private val client = CameraClient()
    private val library = LocalLibrary(app)
    private val prefs = Prefs(app)

    private val _ui = MutableStateFlow(
        UiState(
            theme = prefs.theme,
            autoConnect = prefs.autoConnect,
            autoSyncTime = prefs.autoSyncTime,
            keepScreenOn = prefs.keepScreenOn,
            joinDownloads = prefs.joinDownloads,
        )
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private fun info(message: String) = _events.tryEmit(UiEvent.Info(message))

    /** Announces a finished file and offers to hand it straight to the phone's video player. */
    private fun announceSaved(file: File, extra: String) {
        _events.tryEmit(
            UiEvent.Info(
                message = "Saved ${file.name} · ${file.length().asFileSize()} · $extra",
                actionLabel = "Play",
                action = { playExternally(file) },
            )
        )
    }

    private fun fail(t: Throwable, retry: (() -> Unit)? = null) {
        if (t is CancellationException) return
        _events.tryEmit(UiEvent.Failure(t.userText(), retry))
    }

    private fun set(block: UiState.() -> UiState) { _ui.value = _ui.value.block() }

    // ---- connection -----------------------------------------------------

    /** Called once when the app opens; honours the auto-connect preference. */
    fun onStart() {
        if (prefs.autoConnect && _ui.value.conn == ConnState.Idle) connect()
    }

    fun connect() {
        if (_ui.value.conn == ConnState.Connecting) return
        set { copy(conn = ConnState.Connecting, connError = null) }
        binder.bind { bound ->
            if (!bound) {
                set { copy(conn = ConnState.Failed, connError = CamError.NoWifi().text) }
                return@bind
            }
            client.ip = binder.cameraIp()
            viewModelScope.launch { handshake() }
        }
    }

    private suspend fun handshake() {
        runCatching {
            val status = client.status(binder.currentSsid())
            val rtsp = client.rtspUrl()
            set {
                copy(
                    conn = ConnState.Connected, connError = null,
                    status = status, rtspUrl = rtsp, link = binder.linkQuality(),
                )
            }
            if (!status.sdMounted) fail(CamError.NoSdCard())
            autoCorrectClock(status)
            startWatchdog()
            refreshLibrary()
        }.onFailure {
            // A wrong-network guess is the most common cause, so say so when the SSID disagrees.
            val hint = if (!binder.onCameraNetwork()) CamError.NoWifi().text else it.userText()
            set { copy(conn = ConnState.Failed, connError = hint) }
        }
    }

    /** The camera's clock resets when it loses power; left alone, every filename lies. */
    private suspend fun autoCorrectClock(status: CameraStatus) {
        if (!prefs.autoSyncTime) return
        val drift = status.clockDriftSeconds ?: return
        if (drift < CLOCK_TOLERANCE_SECONDS) return
        runCatching { client.setTime(cameraTimeNow()) }
            .onSuccess { info("Camera clock was off by ${drift / 60} min — corrected automatically") }
    }

    private fun cameraTimeNow() =
        SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(Date())

    /**
     * Keeps status fresh and notices when the link dies.
     *
     * The camera drops sockets while it writes to the card, so one miss means nothing; two in a row
     * means the Wi-Fi actually went away and it's worth rebinding. Polling pauses during transfers
     * so it doesn't compete for the same slow radio.
     */
    private var watchdog: Job? = null

    private fun startWatchdog() {
        watchdog?.cancel()
        watchdog = viewModelScope.launch {
            var misses = 0
            while (isActive) {
                delay(POLL_INTERVAL_MS)
                val state = _ui.value
                if (!state.connected || state.busy) continue
                runCatching { client.status(binder.currentSsid()) }
                    .onSuccess { status ->
                        misses = 0
                        set { copy(status = status, conn = ConnState.Connected, link = binder.linkQuality()) }
                    }
                    .onFailure {
                        misses++
                        if (misses == 1) return@onFailure
                        set { copy(conn = ConnState.Reconnecting) }
                        client.ip = binder.cameraIp()
                        if (runCatching { client.status(binder.currentSsid()) }.isSuccess) {
                            misses = 0
                            set { copy(conn = ConnState.Connected) }
                        } else if (misses >= LOST_AFTER_MISSES) {
                            set { copy(conn = ConnState.Failed, connError = CamError.Unreachable(client.ip).text) }
                            return@launch
                        }
                    }
            }
        }
    }

    fun disconnect() {
        watchdog?.cancel()
        transferJob?.cancel()
        browseMode = false
        binder.unbind()
        set { UiState(theme = theme, autoConnect = autoConnect, autoSyncTime = autoSyncTime, keepScreenOn = keepScreenOn) }
    }

    // Explicit Job return types: these pass themselves as the snackbar's retry action, and an
    // inferred type can't reference the function it belongs to.
    fun refreshStatus(): Job = viewModelScope.launch {
        runCatching { client.status(binder.currentSsid()) }
            .onSuccess { set { copy(status = it, link = binder.linkQuality()) } }
            .onFailure { fail(it) { refreshStatus() } }
    }

    // ---- recording ------------------------------------------------------

    fun toggleRecording(): Job = viewModelScope.launch {
        val wasRecording = _ui.value.status.recording
        runCatching { if (wasRecording) client.stopRecording() else client.startRecording() }
            .onSuccess { info(if (wasRecording) "Recording stopped" else "Recording started") }
            .onFailure { fail(it) { toggleRecording() } }
        refreshStatus()
    }

    fun emergencyLock(): Job = viewModelScope.launch {
        runCatching { client.emergencyLock() }
            .onSuccess { info("Emergency recording started — footage is going to Locked") }
            .onFailure { fail(it) { emergencyLock() } }
        refreshStatus()
    }

    /** Ends continuous emergency recording. The firmware has no "emrend"; a stop->start clears it. */
    fun endEmergency(): Job = viewModelScope.launch {
        runCatching { client.stopRecording(); client.startRecording() }
            .onSuccess { info("Emergency recording ended") }
            .onFailure { fail(it) { endEmergency() } }
        refreshStatus()
    }

    fun syncTime(): Job = viewModelScope.launch {
        runCatching { client.setTime(cameraTimeNow()) }
            .onSuccess { info("Camera clock set from your phone") }
            .onFailure { fail(it) { syncTime() } }
        refreshStatus()
    }

    // ---- files ----------------------------------------------------------

    // Browse mode: stop recording ONCE while in Files, restart ONCE on leave. Avoids the
    // junk-clip churn from stop/start per refresh.
    @Volatile private var browseMode = false

    fun loadFiles(): Job = viewModelScope.launch {
        set { copy(loadingFiles = true) }
        runCatching {
            if (!browseMode) {
                if (client.isRecording()) client.stopRecording()
                browseMode = true
            }
            val norm = client.listClips("norm")
            val emr = client.listClips("emr")
            set { copy(normClips = norm, emrClips = emr, loadingFiles = false) }
            refreshStatus()
        }.onFailure {
            set { copy(loadingFiles = false) }
            fail(it) { loadFiles() }
        }
    }

    /** Call when leaving the Files tab / backgrounding — restart recording once. */
    fun exitBrowseMode() {
        if (!browseMode) return
        browseMode = false
        viewModelScope.launch {
            // A dashcam left not recording is the worst outcome here, so this is verified, not
            // assumed, and the user is told when the camera has stopped listening.
            if (!runCatching { client.resumeRecording() }.getOrDefault(false)) fail(CamError.Wedged())
            refreshStatus()
        }
    }

    fun clipUrl(clip: Clip) = client.clipUrl(clip)

    /** Segment URLs in play order — an ExoPlayer playlist plays them as one continuous video. */
    fun sessionUrls(session: Session) = session.clips.map { client.clipUrl(it) }

    fun delete(clips: List<Clip>) = viewModelScope.launch {
        var deleted = 0
        var firstError: Throwable? = null
        var refusals = 0
        for (clip in clips) {
            runCatching { client.delete(clip) }
                .onSuccess { deleted++; refusals = 0 }
                .onFailure {
                    if (firstError == null) firstError = it
                    refusals++
                }
            // Whatever stops the camera deleting rarely applies to one segment alone, and each
            // attempt costs two requests and a wait. Three in a row is enough to stop asking.
            if (refusals >= 3) break
        }
        when {
            firstError != null && deleted == 0 -> fail(firstError!!)
            firstError != null -> info("Deleted $deleted of ${clips.size} — ${firstError!!.userText()}")
            else -> info(if (deleted == 1) "Deleted 1 segment" else "Deleted $deleted segments")
        }
        loadFiles()
    }

    // ---- transfers ------------------------------------------------------

    private var transferJob: Job? = null

    fun cancelTransfer() {
        transferJob?.cancel()
        transferJob = null
        set { copy(transfer = null) }
    }

    private fun startTransfer(title: String, block: suspend () -> Unit) {
        if (_ui.value.transfer != null) {
            info("One transfer at a time — the camera's Wi-Fi can't do more")
            return
        }
        transferJob = viewModelScope.launch {
            set { copy(transfer = Transfer(title, "Starting…", 0)) }
            try {
                block()
            } catch (e: CancellationException) {
                info("Cancelled")
            } catch (e: Throwable) {
                fail(e)
            } finally {
                set { copy(transfer = null) }
                transferJob = null
                refreshLibrary()
            }
        }
    }

    /**
     * Throttled on purpose. Progress fires once per 256 KB buffer, which for a 60 MB segment is
     * hundreds of updates a second — enough state churn to visibly slow the UI down and, ironically,
     * the download with it.
     */
    @Volatile private var lastProgressAt = 0L

    private fun progress(detail: String, percent: Int, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastProgressAt < PROGRESS_THROTTLE_MS) return
        lastProgressAt = now
        set { copy(transfer = transfer?.copy(detail = detail, percent = percent.coerceIn(0, 100))) }
    }

    /**
     * Fetches [clips] into [dir] a few at a time, reporting combined progress and live throughput.
     *
     * A single HTTP stream off this camera runs well under what the Wi-Fi link can carry — the
     * firmware's tiny web server is the limit, not the radio — so several concurrent transfers
     * finish a recording far sooner. Three is the sweet spot; beyond that the camera starts
     * refusing connections while it is also writing video to the card.
     */
    private suspend fun fetchConcurrently(clips: List<Clip>, dir: File, totalBytes: Long): List<File> =
        coroutineScope {
            val gate = Semaphore(PARALLEL_DOWNLOADS)
            val done = AtomicLong(0)
            val startedAt = System.currentTimeMillis()

            clips.map { clip ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        val target = File(dir, clip.name)
                        var counted = 0L
                        try {
                            client.download(clip, target) { written, _ ->
                                val soFar = done.addAndGet(written - counted)
                                counted = written
                                val seconds = (System.currentTimeMillis() - startedAt) / 1000.0
                                val speed = if (seconds > 0.6) soFar / seconds else 0.0
                                val rate = if (speed > 0) " · ${speedLabel(speed)}" else ""
                                progress(
                                    "${soFar.asFileSize()} of ${totalBytes.asFileSize()}$rate",
                                    if (totalBytes > 0) ((soFar * 100) / totalBytes).toInt() else 0,
                                )
                            }
                        } catch (e: Throwable) {
                            // Cancelled or failed: don't leave a truncated video in the library.
                            target.delete()
                            throw e
                        }
                        target
                    }
                }
            }.awaitAll()
        }

    private fun speedLabel(bytesPerSecond: Double) =
        String.format(Locale.US, "%.1f MB/s", bytesPerSecond / 1024 / 1024)

    /**
     * Refuses to start a transfer that can't possibly fit, instead of dying halfway through.
     *
     * Merging is the expensive case: the downloaded segments and the joined copy exist at the same
     * time, so it needs roughly twice the footage size.
     */
    private suspend fun requireSpaceFor(clips: List<Clip>, needsWorkingCopy: Boolean): Long {
        val needed = client.totalBytes(clips)
        val headroom = if (needsWorkingCopy) needed * 2 else needed
        val free = library.freeBytes()
        if (headroom > free) throw CamError.NoSpace(headroom / 1024 / 1024, free / 1024 / 1024)
        return needed
    }

    /** Saves loose segments as-is. Used for a single clip, or when joining is switched off. */
    fun download(clips: List<Clip>) {
        if (clips.isEmpty()) return
        val title = if (clips.size == 1) "Saving ${clips.first().timeLabel}"
        else "Saving ${clips.size} segments"
        startTransfer(title) {
            val total = requireSpaceFor(clips, needsWorkingCopy = false)
            val files = fetchConcurrently(clips, library.dir(), total)
            if (files.size == 1) announceSaved(files.first(), "one segment")
            else info("Saved ${files.size} segments · ${total.asFileSize()}")
        }
    }

    /**
     * Saves a whole recording — one video file by default.
     *
     * The camera cannot write a long file: its firmware closes every clip at 60 s and exposes no
     * setting to change it. So the segments come down together and are remuxed into a single MP4
     * here, which is the only place a 15-minute drive can become a 15-minute video.
     */
    fun saveRecording(session: Session) {
        val clips = session.clips
        val join = prefs.joinDownloads && clips.size > 1
        if (!join) {
            download(clips)
            return
        }
        startTransfer("Saving one video from ${clips.size} segments") {
            val total = requireSpaceFor(clips, needsWorkingCopy = true)
            val cache = File(getApplication<Application>().cacheDir, "merge").apply { mkdirs() }
            try {
                // awaitAll preserves order, so the parts come back in the sequence they must join.
                val parts = fetchConcurrently(clips, cache, total)
                progress("Joining ${clips.size} segments", 92, force = true)
                val out = ClipMerger.merge(parts, File(library.dir(), session.mergedName)) { index ->
                    progress(
                        "Joining ${index + 1} of ${clips.size}",
                        92 + (index + 1) * 8 / clips.size,
                        force = true,
                    )
                }
                announceSaved(out, "~${session.approxMinutes} min")
            } finally {
                cache.deleteRecursively()
            }
        }
    }

    /** Hands a saved file to the phone's video player — watching belongs outside this app. */
    fun playExternally(file: File) {
        if (!library.playExternally(file)) {
            fail(IllegalStateException("No app on this phone can open MP4 files."))
        }
    }

    // ---- library --------------------------------------------------------

    fun refreshLibrary() = viewModelScope.launch {
        runCatching { library.list() to library.totalBytes() }
            .onSuccess { (videos, bytes) -> set { copy(library = videos, libraryBytes = bytes) } }
    }

    fun shareIntent(video: LocalVideo): Intent = library.shareIntent(video)
    fun openIntent(video: LocalVideo): Intent = library.openIntent(video)

    fun exportToGallery(video: LocalVideo): Job = viewModelScope.launch {
        runCatching { library.exportToGallery(video) }
            .onSuccess { info("Copied to $it — it's in your gallery now") }
            .onFailure { fail(it) { exportToGallery(video) } }
    }

    fun deleteLocal(video: LocalVideo) = viewModelScope.launch {
        if (library.delete(video)) info("Removed ${video.name} from this phone")
        else fail(IllegalStateException("Couldn't delete ${video.name}"))
        refreshLibrary()
    }

    // ---- settings -------------------------------------------------------

    fun loadSettings(): Job = viewModelScope.launch {
        set { copy(loadingSettings = true) }
        runCatching { client.readSettings() }
            .onSuccess { set { copy(settings = it, loadingSettings = false) } }
            .onFailure {
                set { copy(loadingSettings = false) }
                fail(it) { loadSettings() }
            }
    }

    fun setSetting(type: String, value: String) = viewModelScope.launch {
        runCatching { client.setSetting(type, value) }
            .onSuccess { info("Saved") }
            .onFailure { fail(it) }
        loadSettings()
    }

    fun setTheme(mode: ThemeMode) { prefs.theme = mode; set { copy(theme = mode) } }
    fun setAutoConnect(on: Boolean) { prefs.autoConnect = on; set { copy(autoConnect = on) } }
    fun setAutoSyncTime(on: Boolean) { prefs.autoSyncTime = on; set { copy(autoSyncTime = on) } }
    fun setKeepScreenOn(on: Boolean) { prefs.keepScreenOn = on; set { copy(keepScreenOn = on) } }
    fun setJoinDownloads(on: Boolean) { prefs.joinDownloads = on; set { copy(joinDownloads = on) } }

    // ---- destructive ----------------------------------------------------

    fun formatSd() = viewModelScope.launch {
        runCatching { client.formatSd() }
            .onSuccess { info("SD card formatted") }
            .onFailure { fail(it) }
        loadFiles(); refreshStatus()
    }

    fun factoryReset() = viewModelScope.launch {
        runCatching { client.factoryReset() }
            .onSuccess { info("Factory reset sent — the camera will restart") }
            .onFailure { fail(it) }
    }

    // ---- diagnostics ----------------------------------------------------

    fun runDiagnostics() = viewModelScope.launch {
        set { copy(checking = true, checks = emptyList()) }
        val results = runCatching { client.diagnose() }.getOrElse {
            listOf(Check("Camera reachable", false, it.userText()))
        }
        set { copy(checking = false, checks = results) }
    }

    override fun onCleared() {
        watchdog?.cancel()
        binder.unbind()
    }

    private companion object {
        const val POLL_INTERVAL_MS = 5_000L
        const val LOST_AFTER_MISSES = 4
        const val CLOCK_TOLERANCE_SECONDS = 120L
        const val PARALLEL_DOWNLOADS = 3
        const val PROGRESS_THROTTLE_MS = 250L
    }
}
