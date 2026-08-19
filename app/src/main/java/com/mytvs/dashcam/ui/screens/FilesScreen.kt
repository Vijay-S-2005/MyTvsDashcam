package com.mytvs.dashcam.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.mytvs.dashcam.DashcamViewModel
import com.mytvs.dashcam.UiState
import com.mytvs.dashcam.model.Clip
import com.mytvs.dashcam.model.Session
import com.mytvs.dashcam.model.toSessions
import com.mytvs.dashcam.ui.components.ConfirmDialog
import com.mytvs.dashcam.ui.components.EmptyState
import com.mytvs.dashcam.ui.components.Gap
import com.mytvs.dashcam.ui.components.ScreenPad
import com.mytvs.dashcam.ui.components.SkeletonList
import com.mytvs.dashcam.ui.components.TransferCard
import com.mytvs.dashcam.ui.components.VideoThumb

/**
 * The card's contents, organised the way a person thinks about them: days, then recordings.
 *
 * The camera writes a fresh file every 60 seconds, so a raw listing is a wall of near-identical
 * names. Segments are regrouped into the drives they came from, and each drive can be watched
 * straight through or saved as a single file.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(vm: DashcamViewModel, state: UiState) {
    var showLocked by remember { mutableStateOf(false) }
    var openDay by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<List<Clip>?>(null) }

    val clips = if (showLocked) state.emrClips else state.normClips
    val byDay = remember(clips) { clips.groupBy { it.dateLabel } }
    val sessionsByDay = remember(byDay) { byDay.mapValues { (_, day) -> day.toSessions() } }
    if (openDay != null && openDay !in byDay) openDay = null

    // Inside a day, back returns to the day list rather than leaving the tab.
    BackHandler(enabled = openDay != null) { openDay = null }

    Column(Modifier.fillMaxSize().padding(horizontal = ScreenPad, vertical = 10.dp)) {

        if (openDay == null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = !showLocked,
                    onClick = { showLocked = false },
                    label = { Text("Normal (${state.normClips.size})") },
                )
                Spacer(Modifier.width(8.dp))
                FilterChip(
                    selected = showLocked,
                    onClick = { showLocked = true },
                    label = { Text("Locked (${state.emrClips.size})") },
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { vm.loadFiles() }) { Icon(Icons.Filled.Refresh, "refresh") }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { openDay = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "back") }
                Column {
                    Text(openDay.orEmpty(), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (showLocked) "Locked recordings" else "Normal recordings",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Text(
            "Recording is paused while you browse — it resumes when you leave this tab.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 6.dp),
        )

        AnimatedVisibility(
            visible = state.transfer != null,
            enter = expandVertically(tween(240)) + fadeIn(),
            exit = shrinkVertically(tween(160)) + fadeOut(),
        ) {
            state.transfer?.let {
                Column {
                    TransferCard(it) { vm.cancelTransfer() }
                    Spacer(Modifier.height(Gap))
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = state.loadingFiles,
            onRefresh = { vm.loadFiles() },
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                state.loadingFiles && clips.isEmpty() -> SkeletonList(count = 5)

                clips.isEmpty() -> EmptyState(
                    Icons.Filled.Inbox,
                    if (showLocked) "No locked recordings" else "No recordings yet",
                    if (showLocked) "Locked clips appear after an impact or an emergency lock."
                    else "Pull down to refresh once the camera has recorded something.",
                )

                openDay == null -> LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(Gap),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(byDay.keys.toList(), key = { it }) { day ->
                        DayCard(
                            day = day,
                            recordings = sessionsByDay[day]?.size ?: 0,
                            segments = byDay[day]?.size ?: 0,
                            onClick = { openDay = day },
                        )
                    }
                }

                else -> LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(Gap),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(sessionsByDay[openDay].orEmpty(), key = { it.first.path }) { session ->
                        SessionCard(
                            vm = vm,
                            session = session,
                            busy = state.busy,
                            onDelete = { pendingDelete = it },
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { doomed ->
        val single = doomed.size == 1
        ConfirmDialog(
            title = if (single) "Delete this segment?" else "Delete this recording?",
            body = if (single) "${doomed.first().name}\n\nIt will be erased from the SD card."
            else "${doomed.size} segments will be erased from the SD card. This can't be undone.",
            confirmLabel = "Delete",
            onConfirm = { vm.delete(doomed); pendingDelete = null },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun DayCard(day: String, recordings: Int, segments: Int, onClick: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Folder, null, Modifier.size(38.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(day, style = MaterialTheme.typography.titleMedium)
                Text(
                    "$recordings recording${if (recordings == 1) "" else "s"} · $segments segments",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * One continuous recording. Playing it streams the segments as a playlist; saving it downloads and
 * remuxes them into a single file.
 */
@Composable
private fun SessionCard(
    vm: DashcamViewModel,
    session: Session,
    busy: Boolean,
    onDelete: (List<Clip>) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                VideoThumb(vm.clipUrl(session.first))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        session.startLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "~${session.approxMinutes} min · ${session.clips.size} segments",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, "more") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Save as separate segments") },
                            leadingIcon = { Icon(Icons.Filled.Download, null) },
                            enabled = !busy,
                            onClick = { menuOpen = false; vm.download(session.clips) },
                        )
                        DropdownMenuItem(
                            text = { Text("Preview in app") },
                            leadingIcon = { Icon(Icons.Filled.PlayArrow, null) },
                            onClick = { menuOpen = false; playing = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Delete recording") },
                            leadingIcon = { Icon(Icons.Filled.Delete, null) },
                            onClick = { menuOpen = false; onDelete(session.clips) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            // Saving one joined video is the primary path: it's what a recording actually is, and
            // the result opens in the phone's own player rather than a cramped in-app view.
            Button(
                onClick = { vm.saveRecording(session) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.MergeType, null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (session.clips.size > 1) "Save as one video (~${session.approxMinutes} min)"
                    else "Save video"
                )
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { playing = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.PlayArrow, null)
                Spacer(Modifier.width(6.dp))
                Text("Quick preview (stream)")
            }

            TextButton(onClick = { expanded = !expanded }) {
                Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
                Spacer(Modifier.width(6.dp))
                Text(if (expanded) "Hide segments" else "Show ${session.clips.size} segments")
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(220)) + fadeIn(),
                exit = shrinkVertically(tween(160)) + fadeOut(),
            ) {
                Column {
                    session.clips.forEach { clip ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                clip.timeLabel,
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = FontFamily.Monospace,
                            )
                            IconButton(onClick = { vm.download(listOf(clip)) }, enabled = !busy) {
                                Icon(Icons.Filled.Download, "download")
                            }
                            IconButton(onClick = { onDelete(listOf(clip)) }) {
                                Icon(Icons.Filled.Delete, "delete")
                            }
                        }
                    }
                }
            }
        }
    }

    if (playing) {
        SessionPlayer(vm.sessionUrls(session), session.clips.size) { playing = false }
    }
}

/** Streams a recording's segments as an ExoPlayer playlist, which plays them as one video. */
@Composable
private fun SessionPlayer(urls: List<String>, count: Int, onClose: () -> Unit) {
    val context = LocalContext.current
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItems(urls.map { MediaItem.fromUri(it) })
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }

    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surface)
                .padding(12.dp)
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(MaterialTheme.shapes.medium)
                    .background(Color.Black)
            ) {
                AndroidView(
                    factory = { PlayerView(it).apply { this.player = player; useController = true } },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Streaming $count segments back to back. Preview stays in the app because only this " +
                    "app is bound to the camera's Wi-Fi — save the video to watch it in your own player.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onClose) { Text("Close") }
            }
        }
    }
}
