package com.mytvs.dashcam.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.mytvs.dashcam.UiState
import com.mytvs.dashcam.ui.components.Gap
import com.mytvs.dashcam.ui.components.RecordingPill
import com.mytvs.dashcam.ui.components.ScreenPad
import com.mytvs.dashcam.ui.components.SignalBars

/**
 * Live view and the controls that matter while sitting in the car.
 *
 * RTSP over a 2.4 GHz link fails often enough that a dead player needs its own explanation and a
 * retry, rather than showing a black rectangle and leaving the user to guess.
 */
@Composable
fun LiveScreen(
    state: UiState,
    onToggleRecording: () -> Unit,
    onEmergency: () -> Unit,
    onEndEmergency: () -> Unit,
    onSyncTime: () -> Unit,
) {
    val context = LocalContext.current
    var playbackError by remember { mutableStateOf<String?>(null) }

    val player = remember {
        ExoPlayer.Builder(context).build().apply { playWhenReady = true }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playbackError = "The live stream dropped (${error.errorCodeName})."
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) playbackError = null
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(state.rtspUrl) {
        if (state.rtspUrl.isNotBlank()) {
            playbackError = null
            player.setMediaItem(MediaItem.fromUri(state.rtspUrl))
            player.prepare()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(ScreenPad),
        verticalArrangement = Arrangement.spacedBy(Gap),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(MaterialTheme.shapes.large)
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { PlayerView(it).apply { this.player = player; useController = true } },
                modifier = Modifier.fillMaxSize(),
            )

            // Scrim so the overlays stay readable over bright daylight footage.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)
                        )
                    )
            )
            Row(
                Modifier.fillMaxWidth().padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RecordingPill(state.status.recording, state.status.emrRecording)
                Spacer(Modifier.weight(1f))
                SignalBars(state.link.bars, tint = Color.White)
                Spacer(Modifier.width(6.dp))
                Text(
                    "${state.link.linkSpeedMbps} Mbps",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }

            StreamErrorOverlay(playbackError) {
                playbackError = null
                player.prepare()
            }
        }

        Text(
            state.rtspUrl,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        AnimatedVisibility(state.status.emrRecording) {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "Emergency recording is on",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            "Everything is saving to the Locked folder until you end it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
            Button(
                onClick = onToggleRecording,
                modifier = Modifier.weight(1f).height(52.dp),
            ) {
                Icon(if (state.status.recording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord, null)
                Spacer(Modifier.width(8.dp))
                Text(if (state.status.recording) "Stop" else "Record")
            }
            if (state.status.emrRecording) {
                Button(
                    onClick = onEndEmergency,
                    modifier = Modifier.weight(1f).height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Filled.LockOpen, null)
                    Spacer(Modifier.width(8.dp))
                    Text("End")
                }
            } else {
                OutlinedButton(
                    onClick = onEmergency,
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Icon(Icons.Filled.Lock, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Emergency")
                }
            }
        }

        ClockDriftNotice(state, onSyncTime)

        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text("What the buttons do", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Record starts and stops the normal loop. Emergency forces every following minute " +
                        "into the protected Locked folder, which the loop never overwrites — use it right " +
                        "after an incident, then tap End.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Covers the video area when RTSP drops, naming the failure and offering one tap to try again. */
@Composable
private fun StreamErrorOverlay(message: String?, onRetry: () -> Unit) {
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    Icons.Filled.VideocamOff, null, Modifier.size(34.dp),
                    tint = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    message.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White,
                )
                TextButton(onClick = onRetry) { Text("Retry stream") }
            }
        }
    }
}

/** The camera clock resets on power loss, which silently misdates every recording. */
@Composable
private fun ClockDriftNotice(state: UiState, onSyncTime: () -> Unit) {
    val drift = state.status.clockDriftSeconds ?: return
    AnimatedVisibility(drift > 120) {
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Schedule, null, tint = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.width(12.dp))
                Text(
                    "The camera clock is off by ${drift / 60} min, so filenames and dates will be wrong.",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = onSyncTime) { Text("Fix") }
            }
        }
    }
}
