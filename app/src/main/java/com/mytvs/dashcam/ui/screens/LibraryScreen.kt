package com.mytvs.dashcam.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFolderUpload
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.mytvs.dashcam.DashcamViewModel
import com.mytvs.dashcam.UiState
import com.mytvs.dashcam.model.LocalVideo
import com.mytvs.dashcam.model.asFileSize
import com.mytvs.dashcam.ui.components.ConfirmDialog
import com.mytvs.dashcam.ui.components.EmptyState
import com.mytvs.dashcam.ui.components.Gap
import com.mytvs.dashcam.ui.components.ScreenPad
import com.mytvs.dashcam.ui.components.VideoThumb

/**
 * Everything already pulled onto the phone, so footage stays watchable after walking away from the
 * car. Saved files sit in app storage where the gallery can't see them, which is why exporting is
 * an explicit action rather than the default.
 */
@Composable
fun LibraryScreen(vm: DashcamViewModel, state: UiState) {
    val context = LocalContext.current
    var pendingDelete by remember { mutableStateOf<LocalVideo?>(null) }

    Column(Modifier.fillMaxSize().padding(horizontal = ScreenPad, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("On this phone", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${state.library.size} file${if (state.library.size == 1) "" else "s"} · ${state.libraryBytes.asFileSize()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { vm.refreshLibrary() }) { Icon(Icons.Filled.Refresh, "refresh") }
        }

        Spacer(Modifier.height(Gap))

        if (state.library.isEmpty()) {
            EmptyState(
                Icons.Filled.PhoneAndroid,
                "Nothing saved yet",
                "Download a segment or use “Save as one” on the Files tab, and it will show up here.",
            )
            return@Column
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(Gap),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            items(state.library, key = { it.file.absolutePath }) { video ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            VideoThumb(video.file.absolutePath)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    video.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                )
                                Text(
                                    "${video.durationLabel} · ${video.sizeLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (video.merged) {
                            Spacer(Modifier.height(8.dp))
                            AssistChip(
                                onClick = {},
                                enabled = false,
                                label = { Text("Joined recording") },
                                leadingIcon = {
                                    Icon(
                                        Icons.AutoMirrored.Filled.MergeType, null,
                                        Modifier.size(AssistChipDefaults.IconSize),
                                    )
                                },
                            )
                        }

                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { context.startActivity(vm.openIntent(video)) }) {
                                Icon(Icons.Filled.PlayArrow, "play")
                            }
                            IconButton(onClick = { context.startActivity(vm.shareIntent(video)) }) {
                                Icon(Icons.Filled.Share, "share")
                            }
                            IconButton(onClick = { vm.exportToGallery(video) }) {
                                Icon(Icons.Filled.DriveFolderUpload, "save to gallery")
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { pendingDelete = video }) {
                                Icon(Icons.Filled.Delete, "delete")
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { video ->
        ConfirmDialog(
            title = "Remove from phone?",
            body = "${video.name}\n\nThe copy on the camera's SD card is untouched.",
            confirmLabel = "Remove",
            onConfirm = { vm.deleteLocal(video); pendingDelete = null },
            onDismiss = { pendingDelete = null },
        )
    }
}
