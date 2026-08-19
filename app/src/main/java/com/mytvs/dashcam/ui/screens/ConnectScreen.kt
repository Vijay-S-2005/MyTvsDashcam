package com.mytvs.dashcam.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mytvs.dashcam.UiState
import com.mytvs.dashcam.model.ConnState

/**
 * Landing screen. A radar sweep stands in for "looking for the camera" and the copy names the two
 * things that actually go wrong: the phone isn't on the camera's Wi-Fi, or Location is denied and
 * Android therefore hides the network details this app needs.
 */
@Composable
fun ConnectScreen(state: UiState, onConnect: () -> Unit) {
    val connecting = state.conn == ConnState.Connecting

    Column(
        Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(176.dp), contentAlignment = Alignment.Center) {
            if (connecting) Radar()
            Icon(
                Icons.Filled.Videocam, null, Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(Modifier.height(20.dp))
        Text("myTVS Dashcam", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            if (connecting) "Looking for the camera…"
            else "Join the camera's Wi-Fi (MYTVS_…), then connect. Mobile data can stay on.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        AnimatedVisibility(
            visible = state.connError != null,
            enter = slideInVertically { it / 2 } + fadeIn(),
        ) {
            Card(
                Modifier.padding(top = 20.dp).fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Row(Modifier.padding(14.dp)) {
                    Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        state.connError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }

        Spacer(Modifier.height(28.dp))
        if (connecting) {
            CircularProgressIndicator()
        } else {
            Button(onClick = onConnect, modifier = Modifier.fillMaxWidth(0.75f).height(52.dp)) {
                Icon(Icons.Filled.Wifi, null)
                Spacer(Modifier.width(10.dp))
                Text("Connect to camera")
            }
        }

        Spacer(Modifier.height(18.dp))
        Text(
            "Location permission is required — Android hides Wi-Fi details without it.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** Three rings expanding outward on a stagger. */
@Composable
private fun Radar() {
    val transition = rememberInfiniteTransition(label = "radar")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
        label = "phase",
    )
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize()) {
        val maxRadius = size.minDimension / 2
        repeat(3) { i ->
            val p = (phase + i / 3f) % 1f
            drawCircle(
                color = color.copy(alpha = (1f - p) * 0.45f),
                radius = maxRadius * p,
                center = Offset(size.width / 2, size.height / 2),
                style = Stroke(width = 3f),
            )
        }
    }
}
