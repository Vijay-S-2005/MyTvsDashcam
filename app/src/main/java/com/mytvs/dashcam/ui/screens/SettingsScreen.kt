package com.mytvs.dashcam.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mytvs.dashcam.DashcamViewModel
import com.mytvs.dashcam.UiState
import com.mytvs.dashcam.model.Setting
import com.mytvs.dashcam.model.ThemeMode
import com.mytvs.dashcam.ui.components.ConfirmDialog
import com.mytvs.dashcam.ui.components.Gap
import com.mytvs.dashcam.ui.components.ScreenPad
import com.mytvs.dashcam.ui.components.SectionTitle
import com.mytvs.dashcam.ui.components.SkeletonList

/**
 * Camera settings, then app settings, then the two irreversible buttons.
 *
 * Only parameters this firmware actually accepts are listed — the rest answer -2222 — and each one
 * carries a plain description, because names like GSR_PARKING mean nothing to a driver.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: DashcamViewModel, state: UiState) {
    var confirmFormat by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    if (state.loadingSettings && state.settings.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(ScreenPad)) { SkeletonList(count = 5, height = 110.dp) }
        return
    }

    val groups = state.settings.groupBy { it.group }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = ScreenPad),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(Gap),
    ) {
        groups.forEach { (group, settings) ->
            item(key = "group_$group") { SectionTitle(group) }
            items(settings, key = { it.type }) { setting -> SettingCard(setting, vm) }
        }

        item(key = "app_prefs") { SectionTitle("This app") }
        item(key = "prefs_card") {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    PrefRow(
                        "Connect automatically",
                        "Bind to the camera's Wi-Fi as soon as the app opens.",
                        state.autoConnect,
                    ) { vm.setAutoConnect(it) }
                    PrefRow(
                        "Fix the camera clock",
                        "Correct the camera's time from your phone whenever it has drifted.",
                        state.autoSyncTime,
                    ) { vm.setAutoSyncTime(it) }
                    PrefRow(
                        "Save recordings as one video",
                        "The camera can only write 60-second segments. Leave this on and saving a " +
                            "recording joins them into a single file.",
                        state.joinDownloads,
                    ) { vm.setJoinDownloads(it) }
                    PrefRow(
                        "Keep the screen awake",
                        "Useful while the live view is up or a long download is running.",
                        state.keepScreenOn,
                    ) { vm.setKeepScreenOn(it) }

                    Spacer(Modifier.height(14.dp))
                    Text("Appearance", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        ThemeMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = state.theme == mode,
                                onClick = { vm.setTheme(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size),
                                label = { Text(mode.name) },
                            )
                        }
                    }
                }
            }
        }

        item(key = "danger") { SectionTitle("Danger zone") }
        item(key = "danger_card") {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "Neither of these can be undone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(Gap)) {
                        OutlinedButton(onClick = { confirmFormat = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.DeleteSweep, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Format SD")
                        }
                        OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.RestartAlt, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Reset")
                        }
                    }
                }
            }
        }
    }

    if (confirmFormat) {
        ConfirmDialog(
            title = "Format the SD card?",
            body = "Every recording on the card is erased, including locked ones.",
            confirmLabel = "Format",
            onConfirm = { vm.formatSd(); confirmFormat = false },
            onDismiss = { confirmFormat = false },
        )
    }
    if (confirmReset) {
        ConfirmDialog(
            title = "Factory reset the camera?",
            body = "All camera settings return to defaults and the camera restarts.",
            confirmLabel = "Reset",
            onConfirm = { vm.factoryReset(); confirmReset = false },
            onDismiss = { confirmReset = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingCard(setting: Setting, vm: DashcamViewModel) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(setting.label, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(
                setting.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            if (setting.options.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    setting.options.forEach { option ->
                        FilterChip(
                            selected = option.send == setting.selected,
                            onClick = {
                                if (option.send != setting.selected) vm.setSetting(setting.type, option.send)
                            },
                            label = { Text(option.label) },
                        )
                    }
                }
            } else {
                AssistChip(onClick = {}, enabled = false, label = { Text(setting.rawValue) })
            }
        }
    }
}

@Composable
private fun PrefRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
