package com.mytvs.dashcam.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mytvs.dashcam.UiState
import com.mytvs.dashcam.ui.components.CheckRow
import com.mytvs.dashcam.ui.components.Gap
import com.mytvs.dashcam.ui.components.ScreenPad
import com.mytvs.dashcam.ui.components.SectionTitle
import com.mytvs.dashcam.ui.components.SignalBars
import com.mytvs.dashcam.ui.components.StatRow
import com.mytvs.dashcam.ui.components.StorageRing

/**
 * Device facts, card usage, and a self-test.
 *
 * The self-test walks the same endpoints the app depends on and names whichever one is failing, so
 * "it isn't working" becomes something specific without needing a laptop and curl.
 */
@Composable
fun StatusScreen(
    state: UiState,
    onSyncTime: () -> Unit,
    onRefresh: () -> Unit,
    onRunChecks: () -> Unit,
) {
    val status = state.status

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(ScreenPad),
        verticalArrangement = Arrangement.spacedBy(Gap),
    ) {
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                StorageRing(
                    fraction = status.sdUsedFraction,
                    label = "card used",
                    sub = "${status.sdFreeMb} MB free",
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (status.sdMounted) "SD card mounted · ${status.sdTotalMb} MB total"
                    else "No SD card detected",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.sdMounted) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.error,
                )
            }
        }

        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StatRow("Model", status.model)
                StatRow("Product", status.product)
                StatRow("Firmware", status.firmware)
                HorizontalDivider()
                StatRow("Camera clock", status.rtc)
                StatRow(
                    "Recording",
                    when {
                        status.emrRecording -> "EMERGENCY"
                        status.recording -> "running"
                        else -> "stopped"
                    },
                    highlight = status.recording || status.emrRecording,
                )
                StatRow("Work mode", status.workmode)
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Wi-Fi",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SignalBars(state.link.bars)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${state.link.label} · ${state.link.rssi} dBm",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                StatRow("Network", status.ssid)
                StatRow("Stream channel", status.channel)
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Gap)) {
            Button(onClick = onSyncTime, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Schedule, null)
                Spacer(Modifier.width(6.dp))
                Text("Sync clock")
            }
            OutlinedButton(onClick = onRefresh, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Refresh, null)
                Spacer(Modifier.width(6.dp))
                Text("Refresh")
            }
        }

        SectionTitle("Self-test")
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "Checks each part of the camera the app talks to and reports what answers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Button(onClick = onRunChecks, enabled = !state.checking) {
                    if (state.checking) {
                        CircularProgressIndicator(
                            Modifier.height(16.dp).width(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(Icons.Filled.MonitorHeart, null)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.checking) "Running…" else "Run diagnostics")
                }

                AnimatedVisibility(state.checks.isNotEmpty()) {
                    Column {
                        Spacer(Modifier.height(8.dp))
                        state.checks.forEach { CheckRow(it) }
                    }
                }
            }
        }

        Box(Modifier.height(8.dp))
    }
}
