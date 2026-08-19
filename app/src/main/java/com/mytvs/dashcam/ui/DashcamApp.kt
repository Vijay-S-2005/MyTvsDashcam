package com.mytvs.dashcam.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mytvs.dashcam.DashcamViewModel
import com.mytvs.dashcam.model.UiEvent
import com.mytvs.dashcam.ui.components.ConnectionBanner
import com.mytvs.dashcam.ui.components.RecordingPill
import com.mytvs.dashcam.ui.screens.ConnectScreen
import com.mytvs.dashcam.ui.screens.FilesScreen
import com.mytvs.dashcam.ui.screens.LibraryScreen
import com.mytvs.dashcam.ui.screens.LiveScreen
import com.mytvs.dashcam.ui.screens.SettingsScreen
import com.mytvs.dashcam.ui.screens.StatusScreen
import androidx.compose.runtime.collectAsState

private enum class Tab(val label: String, val icon: ImageVector) {
    Live("Live", Icons.Filled.Videocam),
    Files("Files", Icons.Filled.Folder),
    Saved("Saved", Icons.Filled.PhoneAndroid),
    Settings("Settings", Icons.Filled.Tune),
    Status("Status", Icons.Filled.Info),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashcamApp(vm: DashcamViewModel) {
    val state by vm.ui.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var tab by remember { mutableStateOf(Tab.Live) }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(Unit) { vm.onStart() }

    // Back walks back through the app instead of dropping the user on the home screen. Screens with
    // their own history (Files, when a day is open) register a handler deeper in the tree, and
    // Compose gives the deepest enabled handler priority, so this runs only once they're done.
    BackHandler(enabled = tab != Tab.Live) {
        vm.exitBrowseMode()
        tab = Tab.Live
    }

    // Events carry the one action worth offering: Retry after a failure, Play after a save.
    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            when (event) {
                is UiEvent.Info -> {
                    val result = snackbar.showSnackbar(
                        message = event.message,
                        actionLabel = event.actionLabel,
                        duration = if (event.action != null) SnackbarDuration.Long else SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) event.action?.invoke()
                }

                is UiEvent.Failure -> {
                    val result = snackbar.showSnackbar(
                        message = event.message,
                        actionLabel = if (event.retry != null) "Retry" else null,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) event.retry?.invoke()
                }
            }
        }
    }

    val view = LocalView.current
    SideEffect { view.keepScreenOn = state.keepScreenOn }

    // Leaving the app must hand recording back to the camera, or it sits idle in browse mode.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) vm.exitBrowseMode()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    if (!state.connected) {
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                ConnectScreen(state) { vm.connect() }
            }
        }
        return
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(tab.label) },
                    actions = {
                        RecordingPill(
                            state.status.recording,
                            state.status.emrRecording,
                            Modifier.padding(end = 12.dp),
                        )
                    },
                )
                ConnectionBanner(state.conn) { vm.connect() }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { entry ->
                    NavigationBarItem(
                        selected = tab == entry,
                        onClick = {
                            if (tab == entry) return@NavigationBarItem
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (entry != Tab.Files) vm.exitBrowseMode()
                            tab = entry
                            when (entry) {
                                Tab.Files -> vm.loadFiles()
                                Tab.Saved -> vm.refreshLibrary()
                                Tab.Settings -> vm.loadSettings()
                                Tab.Status -> vm.refreshStatus()
                                Tab.Live -> Unit
                            }
                        },
                        icon = { Icon(entry.icon, null) },
                        label = { Text(entry.label) },
                    )
                }
            }
        },
    ) { padding ->
        // Screens slide in the direction of travel, which keeps the tab bar feeling like a place.
        AnimatedContent(
            targetState = tab,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val offset = if (forward) 1 else -1
                (slideInHorizontally(tween(260)) { it / 6 * offset } + fadeIn(tween(220)))
                    .togetherWith(
                        slideOutHorizontally(tween(220)) { -it / 6 * offset } + fadeOut(tween(140))
                    )
            },
            label = "tabs",
            modifier = Modifier.fillMaxSize().padding(padding),
        ) { current ->
            when (current) {
                Tab.Live -> LiveScreen(
                    state = state,
                    onToggleRecording = { vm.toggleRecording() },
                    onEmergency = { vm.emergencyLock() },
                    onEndEmergency = { vm.endEmergency() },
                    onSyncTime = { vm.syncTime() },
                )
                Tab.Files -> FilesScreen(vm, state)
                Tab.Saved -> LibraryScreen(vm, state)
                Tab.Settings -> SettingsScreen(vm, state)
                Tab.Status -> StatusScreen(
                    state = state,
                    onSyncTime = { vm.syncTime() },
                    onRefresh = { vm.refreshStatus() },
                    onRunChecks = { vm.runDiagnostics() },
                )
            }
        }
    }
}
